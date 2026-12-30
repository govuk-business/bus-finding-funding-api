package uk.gov.business.fundingdata.service;

import static java.util.Objects.requireNonNull;

import java.lang.reflect.RecordComponent;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import uk.gov.business.fundingdata.dto.ChangeSetCounts;
import uk.gov.business.fundingdata.dto.ChangeSetOutcome;
import uk.gov.business.fundingdata.dto.ChangeSetResult;
import uk.gov.business.fundingdata.dto.Lists;
import uk.gov.business.fundingdata.dto.Origin;
import uk.gov.business.fundingdata.dto.ProblemError;
import uk.gov.business.fundingdata.dto.Scheme;
import uk.gov.business.fundingdata.dto.SchemeAtVersion;
import uk.gov.business.fundingdata.dto.SchemeOrigin;
import uk.gov.business.fundingdata.jpa.SchemeEntity;
import uk.gov.business.fundingdata.jpa.repository.OriginRepository;
import uk.gov.business.fundingdata.jpa.repository.SchemeHistoryRepository;
import uk.gov.business.fundingdata.jpa.repository.SchemeRepository;
import uk.gov.business.fundingdata.jpa.repository.SchemeWriter;

/**
 * Checks several changes to schemes, or saves them, as one set.
 *
 * <p>To check a set, this makes every change and then undoes them all, without recording any. So a check cannot say
 * one thing and a save do another. Nobody else sees the changes in the meantime, but a change to one of the same
 * schemes waits until the check has finished.
 */
@Service
public class ChangeSetService {

    // Once for the set, and again if another request adds a scheme with the same ID as it is being saved.
    private static final int MOST_ATTEMPTS = 3;

    private static final List<String> SCHEME_PROPERTIES = Stream.of(Scheme.class.getRecordComponents())
            .map(RecordComponent::getName)
            // Not something that a set can change
            .filter(name -> !name.equals("pageUnchangedOn"))
            .toList();

    private final SchemeRepository schemeRepository;
    private final SchemeHistoryRepository historyRepository;
    private final OriginRepository originRepository;
    private final SchemeWriter schemeWriter;
    private final SchemeChecker schemeChecker;
    private final ListService listService;
    private final JsonMapper jsonMapper;
    private final TransactionTemplate transaction;

    public ChangeSetService(
            SchemeRepository schemeRepository,
            SchemeHistoryRepository historyRepository,
            OriginRepository originRepository,
            SchemeWriter schemeWriter,
            SchemeChecker schemeChecker,
            ListService listService,
            JsonMapper jsonMapper,
            PlatformTransactionManager transactionManager) {
        this.schemeRepository = schemeRepository;
        this.historyRepository = historyRepository;
        this.originRepository = originRepository;
        this.schemeWriter = schemeWriter;
        this.schemeChecker = schemeChecker;
        this.listService = listService;
        this.jsonMapper = jsonMapper;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    /**
     * Checks a set of changes, or saves all of it. If anything is wrong, nothing is saved.
     *
     * @param sent the set as it was sent, which has not been checked
     * @return what happened to each scheme, or for a check what would happen
     * @throws InvalidChangeSetException if the set or any scheme in it breaks a rule, with every problem found
     * @throws ChangeSetOutOfDateException if a scheme is not as it was when the set was checked
     */
    public ChangeSetResult send(JsonNode sent, ChangedBy changedBy) {
        SentChangeSet set = SentChangeSet.read(sent);
        for (int attempt = 1; ; attempt++) {
            try {
                return requireNonNull(transaction.execute(status -> {
                    if (!set.isSave()) {
                        status.setRollbackOnly();
                    }
                    return apply(set, changedBy);
                }));
            } catch (DuplicateKeyException e) {
                // The scheme another request added is there now, so the next attempt reports it.
                if (attempt == MOST_ATTEMPTS) {
                    throw e;
                }
            }
        }
    }

    private ChangeSetResult apply(SentChangeSet set, ChangedBy changedBy) {
        Set<String> ids = set.items().stream()
                .map(SentChangeSet.Item::id)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        // Only those that are locked. One that another request adds after this is new here, so adding it fails, and the
        // set is tried again.
        Map<String, SchemeAtVersion> before = schemes(schemeWriter.lock(ids));
        // If the set could not be read in full, a version may be missing because it was not a number. That is reported
        // with the other problems.
        if (set.isSave() && set.problems().isEmpty()) {
            refuseIfOutOfDate(set, before);
        }
        Map<String, HeldScheme> held = held(before);
        List<CheckedScheme> checked = check(set, ids, held);

        Map<Boolean, List<CheckedScheme>> byWhetherHeld =
                checked.stream().collect(Collectors.partitioningBy(scheme -> held.containsKey(id(scheme))));
        schemeWriter.addAll(byWhetherHeld.get(false).stream()
                .map(scheme -> new SchemeEntity(
                        scheme.scheme(), scheme.areaCodes(), scheme.origin(), scheme.sourceType(), scheme.checkedBy()))
                .toList());
        schemeWriter.prepareToChange(held.keySet());
        for (CheckedScheme scheme : byWhetherHeld.get(true)) {
            schemeWriter.change(
                    scheme.scheme(),
                    requireNonNull(held.get(id(scheme))).areaCodesToSave(scheme),
                    scheme.sourceType(),
                    scheme.checkedBy());
        }
        schemeWriter.write();

        Map<String, SchemeAtVersion> after = schemes(ids);
        var changeSetId = UUID.randomUUID();
        var outcomes = new ArrayList<ChangeSetOutcome>();
        var toRecord = new ArrayList<SchemeWriter.Change>();
        for (CheckedScheme scheme : checked) {
            String id = id(scheme);
            var outcome = outcome(scheme, held.get(id), before.get(id), requireNonNull(after.get(id)), set.isSave());
            if (set.isSave() && outcome.newVersion() != null) {
                toRecord.add(new SchemeWriter.Change(after.get(id).scheme(), outcome.outcome()));
            }
            outcomes.add(outcome);
        }
        schemeWriter.recordAll(toRecord, changedBy.service(), changedBy.tokenId(), changedBy.person(), changeSetId);
        return new ChangeSetResult(
                requireNonNull(set.mode()),
                set.isSave(),
                toRecord.isEmpty() ? null : changeSetId,
                ChangeSetCounts.of(outcomes),
                outcomes,
                notInSet(requireNonNull(set.origin()), ids));
    }

    // Compared before the rules are checked. The person must look again at what they are changing in any case.
    private static void refuseIfOutOfDate(SentChangeSet set, Map<String, SchemeAtVersion> held) {
        var problems = new ArrayList<ProblemError>();
        var seen = new HashSet<String>();
        for (SentChangeSet.Item item : set.items()) {
            SchemeAtVersion scheme = item.id() == null ? null : held.get(item.id());
            // A scheme that is in the set twice is reported when the set is checked.
            if (scheme == null || !seen.add(item.id())) {
                continue;
            }
            if (item.version() == null) {
                problems.add(
                        new ProblemError(
                                item.id(),
                                item.path(),
                                "already-exists",
                                "This scheme was new when the set was checked. Someone has since added a scheme with the same ID"));
            } else if (item.version() != scheme.version()) {
                problems.add(new ProblemError(
                        item.id(),
                        item.path() + "/version",
                        "out-of-date",
                        "This scheme is now at version %d, not %d".formatted(scheme.version(), item.version())));
            }
        }
        if (!problems.isEmpty()) {
            throw new ChangeSetOutOfDateException(problems);
        }
    }

    private List<CheckedScheme> check(SentChangeSet set, Set<String> ids, Map<String, HeldScheme> held) {
        Set<String> used = historyRepository.findUsed(ids);
        Lists lists = listService.getLists();
        // A scheme can be replaced by another in the same set, in any order.
        Set<String> replacements = schemeRepository.findHeld(set.replacements());
        Predicate<String> exists = id -> ids.contains(id) || replacements.contains(id);

        var problems = new ArrayList<>(set.problems());
        var checked = new ArrayList<CheckedScheme>();
        var seen = new HashSet<String>();
        for (SentChangeSet.Item item : set.items()) {
            if (item.scheme() == null) {
                continue;
            }
            String id = item.id();
            HeldScheme scheme = id == null ? null : held.get(id);
            var properties = new SentProperties(item.scheme(), item.path() + "/scheme", id, problems);
            if (id != null && !seen.add(id)) {
                properties.problem("id", "duplicate-scheme", "This scheme is in the set more than once");
            } else if (scheme != null && set.origin() != null && !set.origin().equals(scheme.origin())) {
                properties.problem(
                        "id",
                        "other-origin",
                        "This scheme did not come from this workbook, so a set from the workbook cannot change it");
            } else if (id != null && scheme == null && set.isSave() && item.version() != null) {
                problems.add(new ProblemError(
                        id,
                        item.path() + "/version",
                        "not-found",
                        "There is no scheme with this ID, so it cannot be at version " + item.version()));
            } else if (id != null && scheme == null && used.contains(id)) {
                // Its history is kept, and another scheme with the same ID would continue it.
                properties.problem(
                        "id", "identifier-used", "This ID was used by a scheme that is no longer held. Choose another");
            }
            Origin origin = scheme == null ? set.origin() : scheme.origin();
            CheckedScheme passed = schemeChecker.check(properties, scheme, origin, lists, exists);
            if (passed != null) {
                checked.add(passed);
            }
        }
        if (!problems.isEmpty()) {
            throw new InvalidChangeSetException(problems);
        }
        return checked;
    }

    private ChangeSetOutcome outcome(
            CheckedScheme checked,
            @Nullable HeldScheme held,
            @Nullable SchemeAtVersion before,
            SchemeAtVersion after,
            boolean saved) {
        String id = id(checked);
        if (held == null || before == null) {
            return new ChangeSetOutcome(id, "added", null, saved ? 1 : null, null);
        }
        if (held.isSame(after.scheme(), checked)) {
            return new ChangeSetOutcome(id, "unchanged", before.version(), null, null);
        }
        return new ChangeSetOutcome(
                id,
                held.kindOfChange(after.scheme()),
                before.version(),
                saved ? before.version() + 1 : null,
                changedProperties(held, after.scheme(), checked));
    }

    // By the names they are published and sent under.
    private List<String> changedProperties(HeldScheme held, Scheme after, CheckedScheme checked) {
        JsonNode old = jsonMapper.valueToTree(held.scheme());
        JsonNode now = jsonMapper.valueToTree(after);
        var names = new ArrayList<String>();
        for (String name : SCHEME_PROPERTIES) {
            if (!Objects.equals(old.get(name), now.get(name))) {
                names.add(name);
            }
        }
        if (!Objects.equals(held.sourceType(), checked.sourceType())) {
            names.add("sourceType");
        }
        if (!Objects.equals(held.checkedBy(), checked.checkedBy())) {
            names.add("checkedBy");
        }
        return names;
    }

    private List<SchemeOrigin> notInSet(Origin origin, Set<String> ids) {
        return originRepository.findAll(null, origin.kind(), origin.reference()).stream()
                .filter(scheme -> !ids.contains(scheme.id()))
                .toList();
    }

    private Map<String, SchemeAtVersion> schemes(Collection<String> ids) {
        return schemeRepository.findByIds(ids).stream()
                .collect(Collectors.toMap(scheme -> scheme.scheme().id(), Function.identity()));
    }

    private Map<String, HeldScheme> held(Map<String, SchemeAtVersion> schemes) {
        var held = new HashMap<String, HeldScheme>();
        for (SchemeOrigin origin : originRepository.findByIds(schemes.keySet())) {
            held.put(
                    origin.id(),
                    new HeldScheme(requireNonNull(schemes.get(origin.id())).scheme(), origin));
        }
        return held;
    }

    private static String id(CheckedScheme scheme) {
        return scheme.scheme().id();
    }
}
