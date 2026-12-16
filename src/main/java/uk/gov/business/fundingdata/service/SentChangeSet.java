package uk.gov.business.fundingdata.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;
import uk.gov.business.fundingdata.dto.ChangeSet;
import uk.gov.business.fundingdata.dto.Origin;
import uk.gov.business.fundingdata.dto.ProblemError;

/**
 * A set of changes as it was sent. The schemes in it have not been checked.
 *
 * @param mode whether to check or to save. Null if it was not given or is not one of the two
 * @param origin where every scheme in the set comes from. Null if there is anything wrong with it
 * @param problems what is wrong with the set itself, to be reported with what is wrong with the schemes
 */
record SentChangeSet(@Nullable String mode, @Nullable Origin origin, List<Item> items, List<ProblemError> problems) {

    /**
     * One scheme in the set.
     *
     * @param path where it is in the request, as a JSON Pointer
     * @param id the scheme's ID, or null if it is missing or is not one the API can use
     * @param version the version the scheme was at when the set was checked. Null if it was new
     * @param scheme the scheme, or null if it is missing or is not an object
     */
    record Item(
            String path,
            @Nullable String id,
            @Nullable Integer version,
            @Nullable JsonNode scheme) {}

    /** @throws InvalidChangeSetException if there are no schemes to check, or too many */
    static SentChangeSet read(JsonNode sent) {
        var problems = new ArrayList<ProblemError>();
        if (!sent.isObject()) {
            problems.add(new ProblemError(null, "wrong-type", "Send one set of changes, as a JSON object"));
            throw new InvalidChangeSetException(problems);
        }
        var properties = new SentProperties(sent, "", problems);
        String mode = SchemeChecker.fromList(properties, "mode", Set.copyOf(ChangeSet.MODES), true);
        Origin origin = SchemeChecker.workbookOrigin(properties);

        int howMany = properties.howMany("changes");
        if (howMany > ChangeSet.MOST_CHANGES) {
            properties.problem(
                    "changes", "too-many", "A set can hold at most %,d changes".formatted(ChangeSet.MOST_CHANGES));
        } else if (properties.isEmptyList("changes")) {
            properties.problem("changes", "empty-set", "The set has no changes in it");
        } else if (howMany == 0) {
            // Reports that it is missing or is not a list.
            properties.requiredList("changes");
        }
        properties.refuseOthers();
        if (howMany == 0 || howMany > ChangeSet.MOST_CHANGES) {
            throw new InvalidChangeSetException(problems);
        }

        var items = new ArrayList<Item>();
        JsonNode changes = sent.get("changes");
        for (int position = 0; position < changes.size(); position++) {
            items.add(item(changes.get(position), "/changes/" + position, problems));
        }
        return new SentChangeSet(mode, origin, items, problems);
    }

    boolean isSave() {
        return ChangeSet.SAVE.equals(mode);
    }

    /** The IDs of the schemes that others in the set say they are replaced by. They have not been checked. */
    Set<String> replacements() {
        return items.stream()
                .map(Item::scheme)
                .filter(Objects::nonNull)
                .map(scheme -> id(scheme.get("replacedBy")))
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
    }

    private static Item item(JsonNode sent, String path, List<ProblemError> problems) {
        if (!sent.isObject()) {
            problems.add(new ProblemError(path, "wrong-type", "Each change must be an object"));
            return new Item(path, null, null, null);
        }
        JsonNode scheme = sent.get("scheme");
        String id = scheme == null ? null : id(scheme.get("id"));
        var properties = new SentProperties(sent, path, id, problems);
        Integer version = properties.wholeNumber("version", Integer.MAX_VALUE);
        boolean isScheme = properties.requiredObject("scheme") != null;
        properties.refuseOthers();
        return new Item(path, id, version, isScheme ? scheme : null);
    }

    // Anything wrong with the ID is reported when the scheme is checked.
    private static @Nullable String id(@Nullable JsonNode id) {
        return id != null && id.isString() && SchemeChecker.isIdentifier(id.asString()) ? id.asString() : null;
    }
}
