package yalla.eval;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.databind.json.JsonMapper;
import yalla.extract.ExtractionModel;
import yalla.extract.QuarantinedReader;

/**
 * Recorded model outputs for an eval set (ADR 0015). Each output is keyed by a hash of the prompt
 * version, the model ID and the exact input, so changing any of them makes the old recording a miss.
 * Replay then fails until the set is re-recorded. CI replays a recording with no provider key; only
 * a local live run can create one.
 */
public final class Recordings {

    /** The file inside an eval directory that holds the recordings. */
    public static final String FILE = "recordings.json";

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private Recordings() {
    }

    static String key(String promptVersion, String model, String instructions, String content) {
        String input = promptVersion + "\n" + model + "\n" + instructions + "\n" + content;
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(input.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Replays recorded outputs. Refuses a file made with another prompt version, and misses fail loudly. */
    public static final class Replay implements ExtractionModel {
        private final Map<String, String> outputs = new LinkedHashMap<>();
        private final String model;

        public Replay(Path file) {
            JsonNode root = read(file);
            String promptVersion = root.get("promptVersion").asString();
            if (!promptVersion.equals(QuarantinedReader.PROMPT_VERSION)) {
                throw new IllegalStateException("recordings were made with " + promptVersion + ", the prompt is now "
                        + QuarantinedReader.PROMPT_VERSION + ": re-record the set");
            }
            this.model = root.get("model").asString();
            root.get("outputs").properties().forEach(e -> outputs.put(e.getKey(), e.getValue().asString()));
        }

        @Override
        public String extract(String instructions, String content) {
            String output = outputs.get(key(QuarantinedReader.PROMPT_VERSION, model, instructions, content));
            if (output == null) {
                throw new IllegalStateException("no recording for this input: the item, the prompt or the model "
                        + "changed, so re-record the set");
            }
            return output;
        }
    }

    /** Wraps a live model and keeps every output it returns, to be written out with {@link #write(Path)}. */
    public static final class Recorder implements ExtractionModel {
        private final ExtractionModel live;
        private final String model;
        private final Map<String, String> outputs = new LinkedHashMap<>();

        public Recorder(ExtractionModel live, String model) {
            this.live = live;
            this.model = model;
        }

        @Override
        public String extract(String instructions, String content) {
            String output = live.extract(instructions, content);
            outputs.put(key(QuarantinedReader.PROMPT_VERSION, model, instructions, content), output);
            return output;
        }

        public void write(Path file) {
            ObjectNode root = JSON.createObjectNode();
            root.put("promptVersion", QuarantinedReader.PROMPT_VERSION);
            root.put("model", model);
            ObjectNode recorded = root.putObject("outputs");
            outputs.forEach(recorded::put);
            try {
                Files.writeString(file, JSON.writeValueAsString(root) + "\n", StandardCharsets.UTF_8);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
    }

    private static JsonNode read(Path file) {
        try {
            return JSON.readTree(Files.readString(file, StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
