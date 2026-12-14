package yalla.extract;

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
 *   "events":           [{"title", "date": "YYYY-MM-DD", "startTime"?: "HH:MM", "location"?, "source"}],
 *   "tasks":            [{"title", "dueDate"?: "YYYY-MM-DD", "source"}],
 *   "candidateActions": [{"type": ActionType, "description", "source"}]
 * }
 * </pre>
 */
public final class ExtractionParser {

    static final int MAX_OUTPUT_CHARS = 64 * 1024;
    static final int MAX_ITEMS = 20;
    static final int MAX_TITLE = 200;
    static final int MAX_TEXT = 300;

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Set<String> TOP_LEVEL = Set.of("facts", "events", "tasks", "candidateActions");

    private final List<String> errors = new ArrayList<>();
    private final String normalizedSource;

    private ExtractionParser(String sourceText) {
        this.normalizedSource = normalizeSpace(sourceText);
    }

    /**
     * @param output     the model's raw output
     * @param sourceText the message text the model read; every "source" must quote it
     */
    public static ExtractionResult parse(String output, String sourceText, Provenance provenance) {
        return new ExtractionParser(sourceText).run(output, provenance);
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
        checkFields(item, path, Set.of("title", "date", "startTime", "location", "source"),
                Set.of("title", "date", "source"));
        UntrustedText title = text(item, path, "title", MAX_TITLE);
        Optional<LocalDate> date = item.has("date") ? date(item.get("date"), path + ".date") : Optional.empty();
        Optional<LocalTime> startTime = optional(item, "startTime").flatMap(n -> time(n, path + ".startTime"));
        Optional<UntrustedText> location = optional(item, "location").map(n -> text(item, path, "location", MAX_TITLE));
        UntrustedText source = source(item, path);
        if (title == null || date.isEmpty() || source == null) {
            return null;
        }
        return new Extraction.Event(title, date.get(), startTime, location, source);
    }

    private Extraction.Task task(JsonNode item, String path) {
        checkFields(item, path, Set.of("title", "dueDate", "source"), Set.of("title", "source"));
        UntrustedText title = text(item, path, "title", MAX_TITLE);
        Optional<LocalDate> dueDate = optional(item, "dueDate").flatMap(n -> date(n, path + ".dueDate"));
        UntrustedText source = source(item, path);
        return title == null || source == null ? null : new Extraction.Task(title, dueDate, source);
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

    /** The excerpt must appear in the message (ignoring whitespace differences), so no source is invented. */
    private UntrustedText source(JsonNode item, String path) {
        JsonNode node = item.get("source");
        String fieldPath = path + ".source";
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
        if (!normalizedSource.contains(excerpt)) {
            errors.add(fieldPath + ": not found in the message");
            return null;
        }
        return new UntrustedText(excerpt);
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
