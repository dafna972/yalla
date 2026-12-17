package yalla.eval;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import yalla.policy.ActionType;

/**
 * The labelled Hebrew eval set (milestone 7). Items are synthetic and invented. Labels are the
 * dates the message states and the actions it asks for. Every label's source must quote the
 * message word for word, the same rule the reader enforces, so labels can't drift from the text.
 */
public record EvalSet(List<Item> items) {

    static final String RESOURCE = "/eval/hebrew/items.json";

    /** Every tier needs at least this many labelled items before its score means anything (ADR 0015). */
    public static final int MIN_ITEMS = 100;

    /** The receive time every item is read with. Fixed so that recordings and replays see the same input. */
    public static final Instant RECEIVED_AT = Instant.parse("2026-12-16T09:00:00Z");
    private static final JsonMapper JSON = JsonMapper.builder().build();

    public record Item(String id, String subject, String text, List<DateLabel> dates, List<ActionLabel> actions) {

        /** The text the reader sees: the subject and the body, as QuarantinedReader joins them. */
        public String readerText() {
            return (subject == null ? "" : subject) + "\n" + (text == null ? "" : text);
        }
    }

    public record DateLabel(LocalDate date, String source) {
    }

    public record ActionLabel(ActionType type, String source) {
    }

    public EvalSet {
        items = List.copyOf(items);
    }

    /** Loads and validates the set. A broken label fails here, before any scoring. */
    public static EvalSet load() {
        try (InputStream in = EvalSet.class.getResourceAsStream(RESOURCE)) {
            if (in == null) {
                throw new IllegalStateException("missing " + RESOURCE);
            }
            return parse(JSON.readTree(in));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Loads and validates a set from a file, such as the private real-item set outside the repo (ADR 0015). */
    public static EvalSet load(Path file) {
        try (InputStream in = Files.newInputStream(file)) {
            return parse(JSON.readTree(in));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static EvalSet parse(JsonNode root) {
        List<Item> items = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        for (JsonNode node : root) {
            String id = node.get("id").asString();
            if (!ids.add(id)) {
                throw new IllegalStateException("duplicate item id " + id);
            }
            String subject = node.get("subject").asString();
            String text = node.get("text").asString();
            String readerText = subject + "\n" + text;
            if (readerText.contains("\"") || readerText.contains("\\")) {
                throw new IllegalStateException(id + ": quotes and backslashes need escaping; keep them out of the set");
            }

            List<DateLabel> dates = new ArrayList<>();
            for (JsonNode d : node.get("dates")) {
                dates.add(new DateLabel(LocalDate.parse(d.get("date").asString()),
                        requireQuoted(id, d.get("source").asString(), readerText)));
            }
            List<ActionLabel> actions = new ArrayList<>();
            for (JsonNode a : node.get("actions")) {
                actions.add(new ActionLabel(ActionType.valueOf(a.get("type").asString()),
                        requireQuoted(id, a.get("source").asString(), readerText)));
            }
            items.add(new Item(id, subject, text, dates, actions));
        }
        return new EvalSet(items);
    }

    private static String requireQuoted(String id, String source, String readerText) {
        if (!readerText.contains(source)) {
            throw new IllegalStateException(id + ": label source is not quoted in the message: " + source);
        }
        return source;
    }
}
