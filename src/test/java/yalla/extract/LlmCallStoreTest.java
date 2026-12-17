package yalla.extract;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import yalla.channel.InboundMessage;

/**
 * Lineage for the reader (ADR 0021), against real Postgres. Each model call writes one row, and no row
 * holds the message text or the model's output.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@Testcontainers
class LlmCallStoreTest {

    /** A phrase that appears only in the message. It must never appear in any lineage column. */
    static final String SENTINEL = "SENTINEL-PHRASE-42";

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    @Autowired
    LlmCallStore store;

    @Autowired
    JdbcClient jdbc;

    @BeforeEach
    void setUp() {
        jdbc.sql("truncate llm_call").update();
    }

    static InboundMessage message(String text) {
        return new InboundMessage("gmail", "msg-lineage-1", "thread-lineage-1", "parent.a@example.com",
                "Fwd: notice", text, List.of(), Instant.parse("2026-12-14T08:00:00Z"));
    }

    @Test
    void aRejectedThenAcceptedReadWritesTwoCallsAndNoContent() {
        String rejected = "{\"facts\": [{\"text\": \"x\", \"source\": \"not in the message\"}], "
                + "\"events\": [], \"tasks\": [], \"candidateActions\": []}";
        String accepted = "{\"facts\": [], \"events\": [], \"tasks\": [], \"candidateActions\": []}";
        List<String> outputs = List.of(rejected, accepted);
        int[] calls = {0};
        ExtractionModel model = (instructions, content) -> outputs.get(calls[0]++);
        QuarantinedReader reader = new QuarantinedReader(model, "test-model", store);

        reader.read(message("The notice says " + SENTINEL + " and nothing else."));

        List<String> rows = jdbc.sql("""
                        select attempt || '|' || outcome || '|' || model || '|' || prompt_version
                        from llm_call where message_id = 'msg-lineage-1' order by attempt
                        """).query(String.class).list();
        assertThat(rows).containsExactly(
                "1|rejected|test-model|" + QuarantinedReader.PROMPT_VERSION,
                "2|ok|test-model|" + QuarantinedReader.PROMPT_VERSION);

        String errors = jdbc.sql("select error_messages from llm_call where attempt = 1").query(String.class).single();
        assertThat(errors).contains("$.facts[0].source: not found in the message");

        // No column may hold the message text, the prompt, or the model's output.
        String everything = jdbc.sql("select concat_ws('|', message_id, model, prompt_version, input_hash, "
                + "coalesce(output_hash, ''), error_messages) from llm_call").query(String.class).list().toString();
        assertThat(everything).doesNotContain(SENTINEL, "The notice says", "not in the message\"");
    }

    @Test
    void theRejectionCounterSeparatesRecoveredMessagesFromFinalRejections() {
        Instant since = Instant.parse("2026-12-01T00:00:00Z");
        // Message A: first call rejected, retry rejected. Message B: first rejected, retry fixes it.
        // Message C: first call accepted. Message D: first call hit a provider error, no retry.
        record("A", 1, LlmCall.Outcome.REJECTED);
        record("A", 2, LlmCall.Outcome.REJECTED);
        record("B", 1, LlmCall.Outcome.REJECTED);
        record("B", 2, LlmCall.Outcome.OK);
        record("C", 1, LlmCall.Outcome.OK);
        record("D", 1, LlmCall.Outcome.ERROR);

        LlmCallStore.RejectionCounts counts = store.rejectionCounts(since);

        assertThat(counts).isEqualTo(new LlmCallStore.RejectionCounts(4, 2, 1, 1));
    }

    private void record(String messageId, int attempt, LlmCall.Outcome outcome) {
        store.record(new LlmCall(messageId, attempt, "test-model", QuarantinedReader.PROMPT_VERSION,
                LlmCall.hash("input " + messageId), outcome == LlmCall.Outcome.ERROR ? null : LlmCall.hash("out"),
                10, 5, 1, outcome, outcome == LlmCall.Outcome.REJECTED ? List.of("$: example") : List.of()));
    }

    @Test
    void aProviderFailureIsRecordedAndRethrown() {
        ExtractionModel broken = (instructions, content) -> {
            throw new IllegalStateException("provider unavailable");
        };
        QuarantinedReader reader = new QuarantinedReader(broken, "test-model", store);

        assertThatThrownBy(() -> reader.read(message("hello")))
                .isInstanceOf(IllegalStateException.class);

        assertThat(jdbc.sql("select outcome from llm_call where attempt = 1").query(String.class).single())
                .isEqualTo("error");
        assertThat(jdbc.sql("select output_hash is null from llm_call where attempt = 1").query(Boolean.class).single())
                .isTrue();
    }

    @Test
    void theDatabaseRefusesAnUnknownOutcome() {
        assertThatThrownBy(() -> jdbc.sql("""
                        insert into llm_call (message_id, attempt, model, prompt_version, input_hash, input_chars, latency_ms, outcome)
                        values ('m', 1, 'x', 'v', 'h', 1, 1, 'maybe')
                        """).update())
                .hasMessageContaining("llm_call_outcome_check");
    }
}
