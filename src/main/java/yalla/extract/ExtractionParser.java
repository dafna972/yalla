package yalla.extract;

import java.text.Normalizer;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiFunction;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import yalla.policy.ActionType;
import yalla.policy.Provenance;

/**
 * Checks the model's output against the extraction schema and turns it into an
 * {@link Extraction}. Strict on purpose: unknown fields, wrong types, overlong text,
 * too many items, or a source excerpt that isn't in the message all reject the whole
 * output. Every error is reported with its JSON path.
 *
 * <pre>
 * {
 *   "facts":            [{"text", "source"}],
 *   "events":           [{"title", "date": "YYYY-MM-DD", "dateText", "startTime"?: "HH:MM", "location"?, "source"}],
 *   "tasks":            [{"title", "dueDate"?: "YYYY-MM-DD", "dueDateText"?, "source"}],
 *   "candidateActions": [{"type": ActionType, "description", "source"}]
 * }
 * </pre>
 *
 * <p>A resolved date must come with the words it was resolved from ("dateText", quoted from the
 * message), and must fall within {@link #MAX_DAYS_BEFORE} days before or {@link #MAX_DAYS_AFTER}
 * days after the day the message was received. The check cannot prove the date is right, only that
 * it is plausible; see ADR 0014.
 */
public final class ExtractionParser {

    static final int MAX_OUTPUT_CHARS = 64 * 1024;
    static final int MAX_ITEMS = 20;
    static final int MAX_TITLE = 200;
    static final int MAX_TEXT = 300;
    static final int MAX_DAYS_BEFORE = 30;
    static final int MAX_DAYS_AFTER = 366;

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Set<String> TOP_LEVEL = Set.of("facts", "events", "tasks", "candidateActions");

    private final List<String> errors = new ArrayList<>();
    private final String normalizedSource;
    private final LocalDate receivedOn;

    private ExtractionParser(String sourceText, LocalDate receivedOn) {
        this.normalizedSource = comparable(sourceText);
        this.receivedOn = receivedOn;
    }

    /**
     * @param output     the model's raw output
     * @param sourceText the message text the model read; every "source" must quote it
     * @param receivedOn the day the message was received, in the school's time zone
     */
    public static ExtractionResult parse(String output, String sourceText, LocalDate receivedOn,
                                         Provenance provenance) {
        return new ExtractionParser(sourceText, receivedOn).run(output, provenance);
    }

    private ExtractionResult run(String output, Provenance provenance) {
        if (output.length() > MAX_OUTPUT_CHARS) {
            return new ExtractionResult.Rejected(List.of("$: output longer than " + MAX_OUTPUT_CHARS + " characters"));
        }
        JsonNode root;
        try {
            root = JSON.readTree(output);
        } catch (JacksonException e) {
            return new ExtractionResult.Rejected(List.of("$: not valid JSON"));
        }
        if (root == null || !root.isObject()) {
            return new ExtractionResult.Rejected(List.of("$: not a JSON object"));
        }
        checkFields(root, "$", TOP_LEVEL, TOP_LEVEL);

        Extraction extraction = new Extraction(
                items(root, "facts", this::fact),
                items(root, "events", this::event),
                items(root, "tasks", this::task),
                items(root, "candidateActions", this::candidateAction),
                provenance);
        return errors.isEmpty()
                ? new ExtractionResult.Extracted(extraction)
                : new ExtractionResult.Rejected(errors);
    }

    private <T> List<T> items(JsonNode root, String name, BiFunction<JsonNode, String, T> reader) {
        JsonNode array = root.get(name);
        String path = "$." + name;
        if (array == null) {
            return List.of();
        }
        if (!array.isArray()) {
            errors.add(path + ": not an array");
            return List.of();
        }
        if (array.size() > MAX_ITEMS) {
            errors.add(path + ": more than " + MAX_ITEMS + " items");
            return List.of();
        }
        List<T> result = new ArrayList<>();
        for (int i = 0; i < array.size(); i++) {
            String itemPath = path + "[" + i + "]";
            JsonNode item = array.get(i);
            if (!item.isObject()) {
                errors.add(itemPath + ": not an object");
                continue;
            }
            T value = reader.apply(item, itemPath);
            if (value != null) {
                result.add(value);
            }
        }
        return result;
    }

    private Extraction.Fact fact(JsonNode item, String path) {
        checkFields(item, path, Set.of("text", "source"), Set.of("text", "source"));
        UntrustedText text = text(item, path, "text", MAX_TEXT);
        UntrustedText source = source(item, path);
        return text == null || source == null ? null : new Extraction.Fact(text, source);
    }

    private Extraction.Event event(JsonNode item, String path) {
        checkFields(item, path, Set.of("title", "date", "dateText", "startTime", "location", "source"),
                Set.of("title", "date", "source"));
        UntrustedText title = text(item, path, "title", MAX_TITLE);
        Optional<LocalDate> date = resolvedDate(item, path, "date", "dateText");
        Optional<LocalTime> startTime = optional(item, "startTime").flatMap(n -> time(n, path + ".startTime"));
        Optional<UntrustedText> location = optional(item, "location").map(n -> text(item, path, "location", MAX_TITLE));
        UntrustedText source = source(item, path);
        if (title == null || date.isEmpty() || source == null) {
            return null;
        }
        return new Extraction.Event(title, date.get(), startTime, location, source);
    }

    private Extraction.Task task(JsonNode item, String path) {
        checkFields(item, path, Set.of("title", "dueDate", "dueDateText", "source"), Set.of("title", "source"));
        UntrustedText title = text(item, path, "title", MAX_TITLE);
        Optional<LocalDate> dueDate = optional(item, "dueDate").isPresent()
                ? resolvedDate(item, path, "dueDate", "dueDateText") : Optional.empty();
        UntrustedText source = source(item, path);
        return title == null || source == null ? null : new Extraction.Task(title, dueDate, source);
    }

    /**
     * A date the model resolved, with the words it came from. The words must be quoted from the
     * message, and the date must be plausible for when the message arrived. Errors are recorded
     * on the path of the date field.
     */
    private Optional<LocalDate> resolvedDate(JsonNode item, String path, String dateField, String textField) {
        JsonNode node = item.get(dateField);
        if (node == null) {
            return Optional.empty(); // checkFields has already reported the missing field
        }
        Optional<LocalDate> date = date(node, path + "." + dateField);
        if (date.isEmpty()) {
            return date;
        }
        if (item.get(textField) == null) {
            errors.add(path + "." + textField + ": missing");
            return Optional.empty();
        }
        if (quoted(item, path, textField) == null) {
            return Optional.empty();
        }
        LocalDate resolved = date.get();
        if (resolved.isBefore(receivedOn.minusDays(MAX_DAYS_BEFORE))
                || resolved.isAfter(receivedOn.plusDays(MAX_DAYS_AFTER))) {
            errors.add(path + "." + dateField + ": outside the range around the message date ("
                    + receivedOn.minusDays(MAX_DAYS_BEFORE) + " to " + receivedOn.plusDays(MAX_DAYS_AFTER) + ")");
            return Optional.empty();
        }
        return date;
    }

    private Extraction.CandidateAction candidateAction(JsonNode item, String path) {
        checkFields(item, path, Set.of("type", "description", "source"), Set.of("type", "description", "source"));
        ActionType type = actionType(item.get("type"), path + ".type");
        UntrustedText description = text(item, path, "description", MAX_TEXT);
        UntrustedText source = source(item, path);
        return type == null || description == null || source == null
                ? null : new Extraction.CandidateAction(type, description, source);
    }

    /** Reports unknown fields and missing required ones. */
    private void checkFields(JsonNode object, String path, Set<String> allowed, Set<String> required) {
        for (Map.Entry<String, JsonNode> field : object.properties()) {
            if (!allowed.contains(field.getKey())) {
                errors.add(path + "." + field.getKey() + ": unexpected field");
            }
        }
        for (String name : required) {
            if (!object.has(name)) {
                errors.add(path + "." + name + ": missing");
            }
        }
    }

    /** A present, non-null field. A JSON null counts as absent for optional fields. */
    private static Optional<JsonNode> optional(JsonNode item, String name) {
        JsonNode node = item.get(name);
        return node == null || node.isNull() ? Optional.empty() : Optional.of(node);
    }

    private UntrustedText text(JsonNode item, String path, String name, int maxLength) {
        JsonNode node = item.get(name);
        String fieldPath = path + "." + name;
        if (node == null) {
            return null;
        }
        if (!node.isString()) {
            errors.add(fieldPath + ": not a string");
            return null;
        }
        String value = node.asString().strip();
        if (value.isEmpty()) {
            errors.add(fieldPath + ": empty");
            return null;
        }
        if (value.length() > maxLength) {
            errors.add(fieldPath + ": longer than " + maxLength + " characters");
            return null;
        }
        if (value.chars().anyMatch(Character::isISOControl)) {
            // Titles flow into email subjects and calendar fields later; no line breaks or control codes.
            errors.add(fieldPath + ": contains control characters");
            return null;
        }
        return new UntrustedText(value);
    }

    private UntrustedText source(JsonNode item, String path) {
        return quoted(item, path, "source");
    }

    /** The excerpt must appear in the message (ignoring whitespace differences), so no source is invented. */
    private UntrustedText quoted(JsonNode item, String path, String name) {
        JsonNode node = item.get(name);
        String fieldPath = path + "." + name;
        if (node == null) {
            return null;
        }
        if (!node.isString()) {
            errors.add(fieldPath + ": not a string");
            return null;
        }
        String excerpt = normalizeSpace(node.asString());
        if (excerpt.isEmpty()) {
            errors.add(fieldPath + ": empty");
            return null;
        }
        if (excerpt.length() > MAX_TEXT) {
            errors.add(fieldPath + ": longer than " + MAX_TEXT + " characters");
            return null;
        }
        String key = comparable(excerpt);
        if (key.isEmpty()) {
            errors.add(fieldPath + ": empty");
            return null;
        }
        if (!normalizedSource.contains(key)) {
            errors.add(fieldPath + ": not found in the message");
            return null;
        }
        // The stored excerpt keeps the characters the model wrote; only the comparison is normalized (ADR 0025).
        return new UntrustedText(excerpt);
    }

    /**
     * The form both the message and an excerpt are compared in (ADR 0025): Unicode NFC, format
     * characters removed (bidi marks, zero-width characters), Hebrew niqqud and cantillation marks
     * removed, typographic quote marks unified to ASCII, and whitespace collapsed.
     */
    static String comparable(String text) {
        String nfc = Normalizer.normalize(text, Normalizer.Form.NFC);
        StringBuilder out = new StringBuilder(nfc.length());
        nfc.codePoints().forEach(cp -> {
            if (Character.getType(cp) == Character.FORMAT || isHebrewMark(cp)) {
                return;
            }
            out.appendCodePoint(unifiedQuote(cp));
        });
        return normalizeSpace(out.toString());
    }

    /** Hebrew points (niqqud, dagesh, shin dot) and cantillation marks: combining marks in U+0591 to U+05C7. */
    static boolean isHebrewMark(int cp) {
        return cp >= 0x0591 && cp <= 0x05C7 && Character.getType(cp) == Character.NON_SPACING_MARK;
    }

    /** Single and double quote marks, including Hebrew geresh and gershayim, mapped to ASCII. */
    static int unifiedQuote(int cp) {
        return switch (cp) {
            case 0x2018, 0x2019, 0x201A, 0x201B, 0x2032, 0x05F3 -> '\'';
            case 0x201C, 0x201D, 0x201E, 0x201F, 0x2033, 0x05F4, 0x00AB, 0x00BB -> '"';
            default -> cp;
        };
    }

    private Optional<LocalDate> date(JsonNode node, String path) {
        try {
            return Optional.of(LocalDate.parse(node.isString() ? node.asString() : ""));
        } catch (DateTimeParseException e) {
            errors.add(path + ": not a date (YYYY-MM-DD)");
            return Optional.empty();
        }
    }

    private Optional<LocalTime> time(JsonNode node, String path) {
        String value = node.isString() ? node.asString() : "";
        if (!value.matches("\\d{2}:\\d{2}")) {
            errors.add(path + ": not a time (HH:MM)");
            return Optional.empty();
        }
        try {
            return Optional.of(LocalTime.parse(value));
        } catch (DateTimeParseException e) {
            errors.add(path + ": not a time (HH:MM)");
            return Optional.empty();
        }
    }

    private ActionType actionType(JsonNode node, String path) {
        if (node == null) {
            return null;
        }
        try {
            return ActionType.valueOf(node.isString() ? node.asString() : "");
        } catch (IllegalArgumentException e) {
            errors.add(path + ": unknown action type");
            return null;
        }
    }

    private static String normalizeSpace(String text) {
        return text.strip().replaceAll("\\s+", " ");
    }
}
