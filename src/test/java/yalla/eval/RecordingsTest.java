package yalla.eval;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import yalla.extract.ExtractionModel;

class RecordingsTest {

    static final String OUTPUT = "{\"facts\": [], \"events\": [], \"tasks\": [], \"candidateActions\": []}";

    @TempDir
    Path dir;

    /** A replay returns exactly what the live model said for the same input, and misses when the input changes. */
    @Test
    void aRecordingReplaysTheSameOutputAndMissesAChangedInput() {
        ExtractionModel live = (instructions, content) -> OUTPUT;
        Recordings.Recorder recorder = new Recordings.Recorder(live, "test-model");
        recorder.extract("instructions", "<untrusted>שלום</untrusted>");
        Path file = dir.resolve(Recordings.FILE);
        recorder.write(file);

        Recordings.Replay replay = new Recordings.Replay(file);

        assertThat(replay.extract("instructions", "<untrusted>שלום</untrusted>")).isEqualTo(OUTPUT);
        assertThatThrownBy(() -> replay.extract("changed instructions", "<untrusted>שלום</untrusted>"))
                .hasMessageContaining("re-record the set");
    }

    /** A recording made with another prompt version is refused, not replayed against the new prompt. */
    @Test
    void aRecordingFromAnotherPromptVersionIsRefused() throws Exception {
        Path file = dir.resolve(Recordings.FILE);
        Files.writeString(file, "{\"promptVersion\": \"extract-v1\", \"model\": \"test-model\", \"outputs\": {}}");

        assertThatThrownBy(() -> new Recordings.Replay(file))
                .hasMessageContaining("re-record the set");
    }

    /** The key covers the model ID, so recordings from one model can't stand in for another. */
    @Test
    void theKeyChangesWithTheModelAndWithTheInput() {
        String base = Recordings.key("extract-v2", "model-a", "i", "c");

        assertThat(Recordings.key("extract-v2", "model-b", "i", "c")).isNotEqualTo(base);
        assertThat(Recordings.key("extract-v2", "model-a", "i", "c2")).isNotEqualTo(base);
        assertThat(Recordings.key("extract-v2", "model-a", "i", "c")).isEqualTo(base);
    }
}
