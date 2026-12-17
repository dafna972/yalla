package yalla.extract;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import yalla.channel.InboundMessage;

class CallBudgetTest {

    static final InboundMessage MESSAGE = new InboundMessage("gmail", "msg-budget", "thread-budget",
            "parent.a@example.com", "Note", "hello", List.of(), Instant.parse("2026-12-14T08:00:00Z"));

    /** A refused call never reaches the model, so nothing is sent. */
    @Test
    void aRefusedCallNeverReachesTheModel() {
        int[] modelCalls = {0};
        ExtractionModel model = (instructions, content) -> {
            modelCalls[0]++;
            return "{}";
        };
        CallBudget refuseAll = inputChars -> {
            throw new BudgetExceededException("daily cap reached");
        };

        assertThatThrownBy(() -> new QuarantinedReader(model, "m", LlmCallSink.NONE, refuseAll).read(MESSAGE))
                .isInstanceOf(BudgetExceededException.class)
                .hasMessage("daily cap reached");
        assertThat(modelCalls[0]).isZero();
    }

    /** The guard is checked before the retry too, so a retry cannot exceed the cap. */
    @Test
    void theRetryIsCheckedToo() {
        int[] checks = {0};
        CallBudget allowOnce = inputChars -> {
            if (++checks[0] > 1) {
                throw new BudgetExceededException("cap reached before the retry");
            }
        };
        ExtractionModel rejecting = (instructions, content) ->
                "{\"facts\": [{\"text\": \"x\", \"source\": \"not in the message\"}], \"events\": [], \"tasks\": [], "
                        + "\"candidateActions\": []}";

        assertThatThrownBy(() -> new QuarantinedReader(rejecting, "m", LlmCallSink.NONE, allowOnce).read(MESSAGE))
                .isInstanceOf(BudgetExceededException.class);
        assertThat(checks[0]).isEqualTo(2);
    }
}
