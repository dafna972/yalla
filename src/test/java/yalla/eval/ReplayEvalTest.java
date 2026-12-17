package yalla.eval;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import yalla.channel.InboundMessage;
import yalla.extract.ExtractionResult;
import yalla.extract.QuarantinedReader;

/**
 * Scores recorded model outputs against the labels, with the same gate as the oracle test (ADR 0015).
 *
 * <p>With no system property, it replays the public synthetic set and runs in CI. The set has no
 * recordings until someone runs a live model locally, so the test is skipped until then; a skip
 * means the gate is not enforced yet. With {@code -Deval.dir=...}, it scores the private real-item
 * set in that directory, and a missing recording is a failure.
 */
class ReplayEvalTest {

    static final Path PUBLIC_SET = Path.of("src/test/resources/eval/hebrew");

    @Test
    void theRecordedSetMeetsTheDateGate() {
        String configured = System.getProperty("eval.dir");
        Path dir = configured == null ? PUBLIC_SET : Path.of(configured);
        Path recordings = dir.resolve(Recordings.FILE);
        if (configured == null) {
            assumeTrue(Files.exists(recordings),
                    "no recordings for the public set yet: a live run has to record it first (ADR 0015)");
        }

        EvalSet set = EvalSet.load(dir.resolve("items.json"));
        assertThat(set.items()).as("items in " + dir).hasSizeGreaterThanOrEqualTo(EvalSet.MIN_ITEMS);

        Recordings.Replay model = new Recordings.Replay(recordings);
        List<EvalScorer.ItemResult> results = new ArrayList<>();
        for (EvalSet.Item item : set.items()) {
            InboundMessage message = new InboundMessage("gmail", "msg-" + item.id(), "thread-" + item.id(),
                    "parent.a@example.com", item.subject(), item.text(), List.of(), EvalSet.RECEIVED_AT);
            ExtractionResult result = new QuarantinedReader(model).read(message);
            results.add(new EvalScorer.ItemResult(item, result));
        }

        EvalScorer.Metrics metrics = EvalScorer.score(results);
        System.out.println("[eval] recorded (" + dir + "): " + metrics);
        assertThat(metrics.gateFailures()).isEmpty();
    }
}
