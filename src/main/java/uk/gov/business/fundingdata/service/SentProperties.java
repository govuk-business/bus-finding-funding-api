package uk.gov.business.fundingdata.service;

import java.nio.charset.StandardCharsets;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;
import uk.gov.business.fundingdata.dto.ProblemError;

/**
 * Reads the properties of a JSON object that was sent to the API. A value that is wrong is added to a list of
 * problems and read as if it was not sent, so that every problem can be reported and not only the first.
 *
 * <p>A property sent as null, and an empty list or object, mean the same as one that was not sent.
 */
final class SentProperties {

    private static final Pattern DATE = Pattern.compile("\\d{4}-\\d{2}-\\d{2}");

    // Long enough to recognise a value by, when it is repeated in a message.
    private static final int LONGEST_SHOWN = 60;

    private final JsonNode object;
    private final String path;
    private final @Nullable String schemeId;
    private final List<ProblemError> problems;
    private final Set<String> known = new HashSet<>();

    /**
     * @param object the object sent
     * @param path where it is in the request, as a JSON Pointer. Empty for the whole request
     * @param problems the list that problems are added to
     */
    SentProperties(JsonNode object, String path, List<ProblemError> problems) {
        this(object, path, null, problems);
    }

    /** @param schemeId the scheme that problems are reported against, in a request that holds more than one */
    SentProperties(JsonNode object, String path, @Nullable String schemeId, List<ProblemError> problems) {
        this.object = object;
        this.path = path;
        this.schemeId = schemeId;
        this.problems = problems;
    }

    @Nullable String text(String name) {
        JsonNode value = value(name);
        return value == null ? null : text(value, pointer(name), name);
    }

    @Nullable String requiredText(String name) {
        requireSent(name);
        return text(name);
    }

    @Nullable LocalDate date(String name) {
        String text = text(name);
        if (text == null) {
            return null;
        }
        try {
            if (DATE.matcher(text).matches()) {
                LocalDate date = LocalDate.parse(text);
                // Java has a year 0 and the database does not.
                if (date.getYear() > 0) {
                    return date;
                }
            }
        } catch (DateTimeException _) {
            // A date that does not exist, such as 30 February. Reported below.
        }
        problem(
                name,
                "wrong-type",
                "%s must be a date that exists, written like 2026-12-31, not %s".formatted(name, shown(text)));
        return null;
    }

    @Nullable LocalDate requiredDate(String name) {
        requireSent(name);
        return date(name);
    }

    @Nullable Boolean yesOrNo(String name) {
        JsonNode value = value(name);
        if (value == null) {
            return null;
        }
        if (!value.isBoolean()) {
            problem(name, "wrong-type", name + " must be true or false");
            return null;
        }
        return value.asBoolean();
    }

    /** A whole number from 0 to a highest value. */
    @Nullable Integer wholeNumber(String name, int highest) {
        JsonNode value = value(name);
        if (value == null) {
            return null;
        }
        if (!value.isIntegralNumber()) {
            problem(name, "wrong-type", name + " must be a whole number");
            return null;
        }
        if (!value.canConvertToInt() || value.asInt() < 0 || value.asInt() > highest) {
            problem(name, "out-of-range", "%s must be from 0 to %,d".formatted(name, highest));
            return null;
        }
        return value.asInt();
    }

    /**
     * A list of text values, each different from the others, with the position each was sent in. In the order
     * they were sent, and empty if none was.
     */
    Map<String, Integer> texts(String name) {
        JsonNode list = value(name);
        if (list == null) {
            return Map.of();
        }
        if (!list.isArray()) {
            problem(name, "wrong-type", name + " must be a list");
            return Map.of();
        }
        var texts = new LinkedHashMap<String, Integer>();
        for (int position = 0; position < list.size(); position++) {
            String text = text(list.get(position), itemPointer(name, position), "Each value in " + name);
            if (text != null && texts.putIfAbsent(text, position) != null) {
                problemInList(name, position, "duplicate", "%s is in %s more than once".formatted(shown(text), name));
            }
        }
        return texts;
    }

    /** The properties of an object inside this one, or null if it was not sent. */
    @Nullable SentProperties object(String name) {
        JsonNode value = value(name);
        if (value == null) {
            return null;
        }
        if (!value.isObject()) {
            problem(name, "wrong-type", name + " must be an object");
            return null;
        }
        return new SentProperties(value, pointer(name), schemeId, problems);
    }

    @Nullable SentProperties requiredObject(String name) {
        requireSent(name);
        return object(name);
    }

    /** Whether a property was sent at all, even as null. Only a change to a scheme treats the two differently. */
    boolean wasSent(String name) {
        return object.has(name);
    }

    /** Whether a property was sent with a value, even one that is wrong. */
    boolean has(String name) {
        return value(name) != null;
    }

    /** Reports a list that was not sent, or that is not a list. */
    void requiredList(String name) {
        requireSent(name);
        JsonNode value = value(name);
        if (value != null && !value.isArray()) {
            problem(name, "wrong-type", name + " must be a list");
        }
    }

    /** How many values a list was sent with, whatever they are. None if it was not sent or is not a list. */
    int howMany(String name) {
        JsonNode value = value(name);
        return value != null && value.isArray() ? value.size() : 0;
    }

    /** Whether a list was sent with nothing in it. */
    boolean isEmptyList(String name) {
        JsonNode value = value(name);
        return value != null && value.isArray() && value.isEmpty();
    }

    /** Accepts a property, whatever its value, and does nothing with it. */
    void ignore(String name) {
        known.add(name);
    }

    /** Reports each property that nothing has asked for. Call it after reading all the others. */
    void refuseOthers() {
        for (String name : object.propertyNames()) {
            if (!known.contains(name)) {
                problem(name, "unknown-property", "The API does not recognise the property " + shown(name));
            }
        }
    }

    /** How many problems have been reported, here and anywhere else that shares the list. */
    int howManyProblems() {
        return problems.size();
    }

    void problem(String name, String code, String detail) {
        problems.add(new ProblemError(schemeId, pointer(name), code, detail));
    }

    /** Reports a problem with the value at one position in a list. */
    void problemInList(String name, int position, String code, String detail) {
        problems.add(new ProblemError(schemeId, itemPointer(name, position), code, detail));
    }

    /** A value that was sent, in quotation marks and cut short if it is long, for use in a message. */
    static String shown(String value) {
        return "\"" + (value.length() > LONGEST_SHOWN ? value.substring(0, LONGEST_SHOWN) + "..." : value) + "\"";
    }

    private void requireSent(String name) {
        if (value(name) == null) {
            problem(name, "required", name + " is missing");
        }
    }

    private @Nullable JsonNode value(String name) {
        known.add(name);
        JsonNode value = object.get(name);
        return value == null || value.isNull() ? null : value;
    }

    private @Nullable String text(JsonNode value, String pointer, String what) {
        if (!value.isString()) {
            problems.add(new ProblemError(schemeId, pointer, "wrong-type", what + " must be text"));
            return null;
        }
        String text = value.asString();
        if (text.isBlank()) {
            problems.add(new ProblemError(schemeId, pointer, "empty", what + " must not be empty"));
            return null;
        }
        // The database cannot hold either of these, and neither is ever part of real text.
        if (text.indexOf('\0') >= 0 || !StandardCharsets.UTF_8.newEncoder().canEncode(text)) {
            problems.add(
                    new ProblemError(schemeId, pointer, "pattern", what + " has a character that cannot be saved"));
            return null;
        }
        return text;
    }

    private String pointer(String name) {
        return path + "/" + name.replace("~", "~0").replace("/", "~1");
    }

    private String itemPointer(String name, int position) {
        return pointer(name) + "/" + position;
    }
}
