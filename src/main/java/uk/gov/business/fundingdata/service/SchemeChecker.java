package uk.gov.business.fundingdata.service;

import static java.util.Objects.requireNonNull;
import static uk.gov.business.fundingdata.service.SentProperties.shown;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import uk.gov.business.fundingdata.constants.FundingType;
import uk.gov.business.fundingdata.constants.OriginKind;
import uk.gov.business.fundingdata.dto.Amount;
import uk.gov.business.fundingdata.dto.AreaValue;
import uk.gov.business.fundingdata.dto.Areas;
import uk.gov.business.fundingdata.dto.ListValue;
import uk.gov.business.fundingdata.dto.Lists;
import uk.gov.business.fundingdata.dto.NewScheme;
import uk.gov.business.fundingdata.dto.Origin;
import uk.gov.business.fundingdata.dto.ProblemError;
import uk.gov.business.fundingdata.dto.Scheme;
import uk.gov.business.fundingdata.jpa.repository.SchemeRepository;

/**
 * Checks a scheme that was sent to the API against every rule, and reports all the problems together.
 *
 * <p>The rules are those of the import in the TypeScript API that this replaces. The database enforces most of
 * them as well. They are checked here first so that the person who sent the scheme is told what to put right.
 *
 * <p>The request is read one property at a time, and not straight into a {@link Scheme}, because that would
 * stop at the first value of the wrong type. A property added to {@link Scheme} must be added here too. Until
 * it is, the API refuses it as one it does not recognise, so it cannot be lost without anyone knowing.
 */
@Component
class SchemeChecker {

    private static final Pattern ID = Pattern.compile("[a-z0-9]+([_-][a-z0-9]+)*");
    private static final int LONGEST_ID = 100;

    // It must name a site, with a dot in its name. Any kind of space is refused, not only the plain one.
    private static final Pattern HTTPS_ADDRESS = Pattern.compile(
            "https://[\\w-]+(?:\\.[\\w-]+)+(?::\\d{1,5})?(?:[/?#]\\S*)?", Pattern.UNICODE_CHARACTER_CLASS);

    private static final Set<String> PREMISES_TENURES = Set.of("own", "rent", "either");

    // The details that only one type of funding has.
    private static final Map<FundingType, List<String>> DETAILS = Map.of(
            FundingType.LOAN, List.of("interestRate", "repaymentTerm", "fees"),
            FundingType.GRANT, List.of("contribution", "paidInArrears", "subsidyControlApplies"),
            FundingType.EQUITY, List.of("investmentType", "ownershipExchangeRequired", "followOnInvestmentAvailable"));

    private final ListService listService;
    private final SchemeRepository schemeRepository;
    private final WhoMadeChanges whoMadeChanges;

    SchemeChecker(ListService listService, SchemeRepository schemeRepository, WhoMadeChanges whoMadeChanges) {
        this.listService = listService;
        this.schemeRepository = schemeRepository;
        this.whoMadeChanges = whoMadeChanges;
    }

    /**
     * Reads and checks a scheme. Whether its ID is already used is not checked here.
     *
     * @throws InvalidSchemeException if there is anything wrong with it, with every problem found
     */
    CheckedScheme check(JsonNode sent) {
        return checkOne(sent, null);
    }

    /**
     * Reads and checks a change to a scheme. The rules for a new scheme apply, and its ID, type and origin must be
     * those it has. What is held and not published is kept as it is if it was not sent.
     *
     * @param held the scheme as it is now
     * @throws InvalidSchemeException if there is anything wrong with it, with every problem found
     */
    CheckedScheme checkChange(JsonNode sent, HeldScheme held) {
        return checkOne(sent, held);
    }

    private CheckedScheme checkOne(JsonNode sent, @Nullable HeldScheme held) {
        var problems = new ArrayList<ProblemError>();
        if (!sent.isObject()) {
            problems.add(new ProblemError(null, "wrong-type", "Send one scheme, as a JSON object"));
            throw new InvalidSchemeException(problems);
        }
        var properties = new SentProperties(sent, "", problems);
        Origin origin = held != null && !properties.has("origin") ? held.origin() : origin(properties);
        CheckedScheme checked = check(properties, held, origin, listService.getLists(), schemeRepository::exists);
        if (checked == null || !problems.isEmpty()) {
            throw new InvalidSchemeException(problems);
        }
        return checked;
    }

    /**
     * Reads and checks a scheme, and reports what is wrong with it where the properties report it. A scheme in a set
     * of changes has no origin of its own, so one that was sent is refused here as a property that is not known.
     *
     * @param held the scheme as it is now, or null if it is new
     * @param origin where the scheme came from, or null if that is wrong and has been reported
     * @param exists whether there is a scheme with an ID, for one that replaces this
     * @return the scheme, or null if there is anything wrong with it
     */
    @Nullable CheckedScheme check(
            SentProperties properties,
            @Nullable HeldScheme held,
            @Nullable Origin origin,
            Lists lists,
            Predicate<String> exists) {
        int problemsBefore = properties.howManyProblems();

        String id = id(properties);
        String type = fromList(properties, "type", codes(lists.fundingTypes()), true);
        String name = properties.requiredText("name");
        String provider = properties.requiredText("provider");
        String summary = properties.requiredText("summary");
        String whoCanApply = properties.text("whoCanApply");
        String url = httpsAddress(properties, "url", properties.requiredText("url"));
        String applicationUrl = httpsAddress(properties, "applicationUrl", properties.text("applicationUrl"));
        String status = fromList(properties, "status", codes(lists.statuses()), true);
        LocalDate statusCheckedOn = properties.date("statusCheckedOn");
        String replacedBy =
                replacedBy(properties, held == null ? id : held.scheme().id(), exists);
        String nextRound = properties.text("nextRound");
        LocalDate checkedOn = properties.requiredDate("checkedOn");
        LocalDate reviewBy = reviewBy(properties, checkedOn);
        var areaCodes = new ArrayList<String>();
        Areas areas = areas(properties, lists.areas(), areaCodes);
        Amount amount = amount(properties);
        List<String> sectors = allFromList(properties, "sectors", codes(lists.sectors()));
        List<String> purposes = allFromList(properties, "purposes", codes(lists.purposes()));
        List<String> businessStages = allFromList(properties, "businessStages", codes(lists.businessStages()));
        List<String> legalStructures = allFromList(properties, "legalStructures", codes(lists.legalStructures()));
        List<String> spendTypes = allFromList(properties, "spendTypes", codes(lists.spendTypes()));
        LocalDate closesOn = properties.date("closesOn");
        String supportSpeed = fromList(properties, "supportSpeed", codes(lists.supportSpeeds()), false);
        String decisionTime = properties.text("decisionTime");
        Boolean matchFundingRequired = properties.yesOrNo("matchFundingRequired");
        Integer matchFundingPercent = properties.wholeNumber("matchFundingPercent", 100);
        Boolean premisesRequired = properties.yesOrNo("premisesRequired");
        String premisesTenure = fromList(properties, "premisesTenure", PREMISES_TENURES, false);
        String interestRate = properties.text("interestRate");
        String repaymentTerm = properties.text("repaymentTerm");
        String fees = properties.text("fees");
        String contribution = properties.text("contribution");
        Boolean paidInArrears = properties.yesOrNo("paidInArrears");
        Boolean subsidyControlApplies = properties.yesOrNo("subsidyControlApplies");
        String investmentType = properties.text("investmentType");
        Boolean ownershipExchangeRequired = properties.yesOrNo("ownershipExchangeRequired");
        Boolean followOnInvestmentAvailable = properties.yesOrNo("followOnInvestmentAvailable");
        List<String> eligibility = eligibility(properties);
        String sourceType = fromList(properties, "sourceType", codes(lists.sourceTypes()), false);
        String checkedBy = properties.text("checkedBy");
        if (held != null) {
            checkNothingPermanentChanges(properties, held, id, type, origin);
            sourceType = properties.wasSent("sourceType") ? sourceType : held.sourceType();
            checkedBy = properties.wasSent("checkedBy") ? checkedBy : held.checkedBy();
        }
        // A name, like the person who made a change, is kept only when people are recorded. One held from before is
        // removed by the next change.
        if (!whoMadeChanges.recorded()) {
            checkedBy = null;
        }

        checkDetailsAreForType(properties, held == null ? type : held.scheme().type());
        properties.refuseOthers();
        if (properties.howManyProblems() > problemsBefore || origin == null) {
            return null;
        }

        // With no problems, everything that is required is here.
        var scheme = new Scheme(
                requireNonNull(id),
                requireNonNull(type),
                requireNonNull(name),
                requireNonNull(provider),
                requireNonNull(summary),
                whoCanApply,
                requireNonNull(url),
                applicationUrl,
                requireNonNull(status),
                statusCheckedOn,
                replacedBy,
                nextRound,
                requireNonNull(checkedOn),
                reviewBy,
                areas,
                amount,
                sectors,
                purposes,
                businessStages,
                legalStructures,
                spendTypes,
                closesOn,
                supportSpeed,
                decisionTime,
                matchFundingRequired,
                matchFundingPercent,
                premisesRequired,
                premisesTenure,
                interestRate,
                repaymentTerm,
                fees,
                contribution,
                paidInArrears,
                subsidyControlApplies,
                investmentType,
                ownershipExchangeRequired,
                followOnInvestmentAvailable,
                eligibility);
        return new CheckedScheme(scheme, areaCodes, origin, sourceType, checkedBy);
    }

    // A value that is missing or wrong in itself is null here, and has been reported already.
    private static void checkNothingPermanentChanges(
            SentProperties properties,
            HeldScheme held,
            @Nullable String id,
            @Nullable String type,
            @Nullable Origin origin) {
        if (id != null && !id.equals(held.scheme().id())) {
            properties.problem(
                    "id",
                    "id-mismatch",
                    "id must be the identifier in the address, %s. It does not change"
                            .formatted(shown(held.scheme().id())));
        }
        if (type != null && !type.equals(held.scheme().type())) {
            properties.problem(
                    "type",
                    "type-change",
                    "The type of a scheme cannot change, and this one is %s. Add a new scheme, and close this one with replacedBy set"
                            .formatted(held.scheme().type()));
        }
        if (origin != null && !origin.equals(held.origin())) {
            properties.problem(
                    "origin",
                    "origin-change",
                    "The origin of a scheme does not change. Leave it out to keep it as it is");
        }
    }

    private static @Nullable String id(SentProperties properties) {
        String id = properties.requiredText("id");
        if (id != null && !isIdentifier(id)) {
            properties.problem(
                    "id",
                    "pattern",
                    "id must be lower case letters and numbers, joined by hyphens or underscores, and at most "
                            + LONGEST_ID + " characters");
            return null;
        }
        return id;
    }

    /** Whether a scheme could have this ID. */
    static boolean isIdentifier(String id) {
        return id.length() <= LONGEST_ID && ID.matcher(id).matches();
    }

    private static @Nullable String httpsAddress(SentProperties properties, String name, @Nullable String address) {
        if (address != null && !HTTPS_ADDRESS.matcher(address).matches()) {
            properties.problem(
                    name,
                    "https-only",
                    "%s must be a full web address that starts with https:// and has no spaces, not %s"
                            .formatted(name, shown(address)));
        }
        return address;
    }

    private static @Nullable String replacedBy(
            SentProperties properties, @Nullable String id, Predicate<String> exists) {
        String replacedBy = properties.text("replacedBy");
        if (replacedBy == null) {
            return null;
        }
        if (replacedBy.equals(id)) {
            properties.problem("replacedBy", "unknown-scheme", "A scheme cannot be replaced by itself");
        } else if (!exists.test(replacedBy)) {
            properties.problem(
                    "replacedBy", "unknown-scheme", "There is no scheme with the identifier " + shown(replacedBy));
        }
        return replacedBy;
    }

    private static @Nullable LocalDate reviewBy(SentProperties properties, @Nullable LocalDate checkedOn) {
        LocalDate reviewBy = properties.date("reviewBy");
        if (reviewBy != null && checkedOn != null && reviewBy.isBefore(checkedOn)) {
            properties.problem(
                    "reviewBy",
                    "date-order",
                    "The date to check the scheme again (reviewBy) is before the date it was checked (checkedOn)");
        }
        return reviewBy;
    }

    private static @Nullable Amount amount(SentProperties properties) {
        SentProperties amount = properties.object("amount");
        if (amount == null) {
            return null;
        }
        Integer min = amount.wholeNumber("min", Integer.MAX_VALUE);
        Integer max = amount.wholeNumber("max", Integer.MAX_VALUE);
        amount.refuseOthers();
        if (min != null && max != null && min > max) {
            amount.problem("min", "min-above-max", "The lowest amount is more than the highest amount");
        }
        return new Amount(min == null ? null : min.longValue(), max == null ? null : max.longValue());
    }

    // Countries and regions are published by name, and local authorities by code. They are sent the same way.
    private static @Nullable Areas areas(SentProperties properties, List<AreaValue> known, List<String> areaCodes) {
        SentProperties areas = properties.object("areas");
        if (areas == null) {
            return null;
        }
        var countries = areasAt(areas, "countries", "country", AreaValue::name, known, areaCodes);
        var regions = areasAt(areas, "regions", "region", AreaValue::name, known, areaCodes);
        var localAuthorities = areasAt(areas, "localAuthorities", "local-authority", AreaValue::code, known, areaCodes);
        areas.refuseOthers();
        return new Areas(countries, regions, localAuthorities);
    }

    private static List<String> areasAt(
            SentProperties areas,
            String name,
            String level,
            Function<AreaValue, String> publishedAs,
            List<AreaValue> known,
            List<String> areaCodes) {
        Map<String, String> codes = known.stream()
                .filter(area -> area.level().equals(level))
                .collect(Collectors.toMap(publishedAs, AreaValue::code));
        List<String> sent = allFromList(areas, name, codes.keySet());
        sent.stream().filter(codes::containsKey).map(codes::get).forEach(areaCodes::add);
        return sent;
    }

    private static List<String> eligibility(SentProperties properties) {
        if (!properties.has("eligibility")) {
            properties.problem("eligibility", "required", "eligibility is missing");
            return List.of();
        }
        // Looked at first, so that a list that is far too long is not read.
        if (properties.howMany("eligibility") > NewScheme.MOST_STATEMENTS) {
            properties.problem(
                    "eligibility",
                    "too-many",
                    "eligibility must have no more than %d statements".formatted(NewScheme.MOST_STATEMENTS));
            return List.of();
        }
        Map<String, Integer> eligibility = properties.texts("eligibility");
        if (properties.isEmptyList("eligibility")) {
            properties.problem("eligibility", "required", "eligibility must have at least one statement");
        }
        return List.copyOf(eligibility.keySet());
    }

    /** The origin of a set of changes, which can only come from a workbook. Null if there is anything wrong with it. */
    static @Nullable Origin workbookOrigin(SentProperties properties) {
        SentProperties origin = properties.requiredObject("origin");
        if (origin == null) {
            return null;
        }
        String kind = fromList(origin, "kind", Set.of(OriginKind.WORKBOOK.getCode()), true);
        String reference = reference(origin);
        origin.refuseOthers();
        return kind == null || reference == null ? null : new Origin(kind, reference);
    }

    // Null if it is not there or there is anything wrong with it.
    private static @Nullable Origin origin(SentProperties properties) {
        SentProperties origin = properties.requiredObject("origin");
        if (origin == null) {
            return null;
        }
        String code = fromList(origin, "kind", Set.copyOf(OriginKind.codes()), true);
        OriginKind kind = code == null ? null : OriginKind.of(code).orElseThrow();
        String reference = null;
        if (kind == null) {
            // Whether it should have a reference is not known, so nothing is said about one.
            origin.has("reference");
        } else if (kind.hasReference()) {
            reference = reference(origin);
        } else if (origin.has("reference")) {
            origin.problem(
                    "reference",
                    "only-for-type",
                    "reference is only for an origin of kind workbook or validator, and this one is " + code);
        }
        origin.refuseOthers();
        if (kind == null || (kind.hasReference() && reference == null)) {
            return null;
        }
        return new Origin(kind.getCode(), reference);
    }

    private static @Nullable String reference(SentProperties origin) {
        String reference = origin.requiredText("reference");
        if (reference == null) {
            return null;
        }
        if (reference.codePointCount(0, reference.length()) > Origin.LONGEST_REFERENCE) {
            origin.problem(
                    "reference",
                    "pattern",
                    "reference must be at most %d characters".formatted(Origin.LONGEST_REFERENCE));
            return null;
        }
        // References are matched exactly, so one with a space after it would be taken as another source.
        // The space that does not break a line is common in text copied from a workbook, and strip() leaves it.
        if (isSpace(reference.codePointAt(0)) || isSpace(reference.codePointBefore(reference.length()))) {
            origin.problem("reference", "pattern", "reference must not begin or end with a space");
            return null;
        }
        return reference;
    }

    private static boolean isSpace(int character) {
        return Character.isWhitespace(character) || Character.isSpaceChar(character);
    }

    private static void checkDetailsAreForType(SentProperties properties, @Nullable String type) {
        if (type == null) {
            return;
        }
        for (var funding : FundingType.values()) {
            if (funding.getCode().equals(type)) {
                continue;
            }
            for (String detail : DETAILS.getOrDefault(funding, List.of())) {
                if (properties.has(detail)) {
                    properties.problem(
                            detail,
                            "only-for-type",
                            "%s is only for a scheme of type %s, and this one is %s"
                                    .formatted(detail, funding.getCode(), type));
                }
            }
        }
    }

    // One value from a fixed list. Null if it is not there or is not on the list.
    static @Nullable String fromList(SentProperties properties, String name, Set<String> allowed, boolean required) {
        String value = required ? properties.requiredText(name) : properties.text(name);
        if (value != null && !allowed.contains(value)) {
            properties.problem(name, "not-on-list", notAllowed(name, value));
            return null;
        }
        return value;
    }

    private static List<String> allFromList(SentProperties properties, String name, Set<String> allowed) {
        Map<String, Integer> values = properties.texts(name);
        values.forEach((value, position) -> {
            if (!allowed.contains(value)) {
                properties.problemInList(name, position, "not-on-list", notAllowed(name, value));
            }
        });
        return List.copyOf(values.keySet());
    }

    private static String notAllowed(String name, String value) {
        return "%s is not an allowed value for %s".formatted(shown(value), name);
    }

    private static Set<String> codes(List<ListValue> list) {
        return list.stream().map(ListValue::code).collect(Collectors.toSet());
    }
}
