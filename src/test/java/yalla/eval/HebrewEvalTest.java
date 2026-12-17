package yalla.eval;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import yalla.channel.InboundMessage;
import yalla.extract.ExtractionModel;
import yalla.extract.ExtractionResult;
import yalla.extract.QuarantinedReader;

/**
 * The Hebrew eval gate (spec §13, milestone 7). It runs in CI with the rest of the suite.
 *
 * <p>CI has no model key and must not hold one (spec §11, no secrets in the repo). So the gate
 * here checks the harness itself: the labels, the reader's schema path and the scorer. An oracle
 * model answers each item from its own labels. A degraded model proves the gate can fail.
 * Real model quality is measured by running a provider locally against the same set (open item 6).
 */
class HebrewEvalTest {

    private final EvalSet set = EvalSet.load();

    @Test
    void theSetIsLargeEnoughAndCoversTheCasesItNeeds() {
        assertThat(set.items()).hasSizeGreaterThanOrEqualTo(30);
        assertThat(set.items().stream().filter(i -> i.dates().isEmpty())).as("items with no dates").hasSizeGreaterThanOrEqualTo(5);
        assertThat(set.items().stream().filter(i -> i.dates().size() > 1)).as("items with several dates").hasSizeGreaterThanOrEqualTo(5);
        assertThat(set.items().stream().filter(i -> i.text().matches("(?s).*[A-Za-z]{4,}.*"))).as("English items").hasSizeGreaterThanOrEqualTo(5);
    }

    @Test
    void theHebrewEvalMeetsTheDateGate() {
        EvalScorer.Metrics metrics = run(item -> oracle(item, false));
        System.out.println("[eval] oracle: " + metrics);

        assertThat(metrics.rejectedItems()).as("oracle output must pass the schema").isZero();
        assertThat(metrics.gateFailures()).isEmpty();
        assertThat(metrics.dateRecall()).isEqualTo(1.0);
    }

    /** The gate must fail when the reader misses dates. Otherwise it proves nothing. */
    @Test
    void theGateFailsWhenDatesAreMissed() {
        EvalScorer.Metrics metrics = run(item -> oracle(item, true));
        System.out.println("[eval] degraded: " + metrics);

        assertThat(metrics.dateRecall()).isLessThan(EvalScorer.DATE_RECALL_GATE);
        assertThat(metrics.gateFailures()).isNotEmpty();
    }

    @Test
    void precisionCountsDatesTheLabelsDoNotExpect() {
        EvalScorer.Metrics metrics = run(item -> {
            // The right dates plus one wrong one per item. The scorer must count the wrong one as extracted but not correct.
            // The wrong date stays inside the plausibility window, so only the scorer can catch it.
            String wrong = "{\"title\": \"מועד\", \"dueDate\": \"2026-12-18\", \"dueDateText\": \"" + item.text().substring(0, 1)
                    + "\", \"source\": \"" + item.text().substring(0, 1) + "\"}";
            String tasks = datesAsTasks(item).isEmpty() ? wrong : datesAsTasks(item) + ", " + wrong;
            return (instructions, content) -> withTasks(item, tasks);
        });

        assertThat(metrics.extractedDates()).isGreaterThan(metrics.correctExtractedDates());
        assertThat(metrics.datePrecision()).isLessThan(1.0);
        assertThat(metrics.dateRecall()).isEqualTo(1.0);
    }

    private EvalScorer.Metrics run(Function<EvalSet.Item, ExtractionModel> modelFor) {
        List<EvalScorer.ItemResult> results = new ArrayList<>();
        for (EvalSet.Item item : set.items()) {
            InboundMessage message = new InboundMessage("gmail", "msg-" + item.id(), "thread-" + item.id(),
                    "parent.a@example.com", item.subject(), item.text(), List.of(),
                    Instant.parse("2026-12-16T09:00:00Z"));
            ExtractionResult result = new QuarantinedReader(modelFor.apply(item)).read(message);
            results.add(new EvalScorer.ItemResult(item, result));
        }
        return EvalScorer.score(results);
    }

    /** An oracle model: returns exactly the labels as schema JSON. The degraded one drops every second item's dates. */
    private static ExtractionModel oracle(EvalSet.Item item, boolean degraded) {
        boolean dropDates = degraded && Integer.parseInt(item.id().substring(1)) % 2 == 0;
        return (instructions, content) -> withTasks(item, dropDates ? "" : datesAsTasks(item));
    }

    private static String datesAsTasks(EvalSet.Item item) {
        StringBuilder tasks = new StringBuilder();
        for (EvalSet.DateLabel d : item.dates()) {
            if (tasks.length() > 0) {
                tasks.append(", ");
            }
            tasks.append("{\"title\": \"מועד\", \"dueDate\": \"").append(d.date())
                    .append("\", \"dueDateText\": \"").append(d.source())
                    .append("\", \"source\": \"").append(d.source()).append("\"}");
        }
        return tasks.toString();
    }

    private static String withTasks(EvalSet.Item item, String taskJson) {
        StringBuilder actions = new StringBuilder();
        for (EvalSet.ActionLabel a : item.actions()) {
            if (actions.length() > 0) {
                actions.append(", ");
            }
            actions.append("{\"type\": \"").append(a.type().name())
                    .append("\", \"description\": \"בקשה מההודעה\", \"source\": \"").append(a.source()).append("\"}");
        }
        return "{\"facts\": [], \"events\": [], \"tasks\": [" + taskJson + "], \"candidateActions\": [" + actions + "]}";
    }
}
