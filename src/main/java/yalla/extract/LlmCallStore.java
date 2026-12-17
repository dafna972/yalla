package yalla.extract;

import java.sql.Timestamp;
import java.time.Instant;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Writes each model call's lineage to {@code llm_call} (ADR 0021). Insert-only, so rows are never changed. */
@Repository
public class LlmCallStore implements LlmCallSink {

    private final JdbcClient jdbc;

    public LlmCallStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Rejection counts over the calls made since {@code since} (ADR 0026). A message is rejected only if its
     * retry is rejected too: a first rejection that the retry fixes counts as recovered, not rejected.
     *
     * @param messagesRead          messages with a first call in the window
     * @param firstCallRejected     first calls the parser rejected
     * @param recoveredByRetry      messages whose first call was rejected and whose retry was accepted
     * @param finallyRejected       messages rejected after the retry, which the adults must be told about
     */
    public record RejectionCounts(long messagesRead, long firstCallRejected, long recoveredByRetry,
                                  long finallyRejected) {
    }

    public RejectionCounts rejectionCounts(Instant since) {
        return jdbc.sql("""
                        select count(distinct message_id) filter (where attempt = 1)        as messages_read,
                               count(*) filter (where attempt = 1 and outcome = 'rejected') as first_rejected,
                               count(*) filter (where attempt = 2 and outcome = 'ok' and message_id in (
                                       select message_id from llm_call
                                        where attempt = 1 and outcome = 'rejected' and created_at >= :since))
                                                                                            as recovered,
                               count(*) filter (where attempt = 2 and outcome = 'rejected') as final_rejected
                          from llm_call
                         where created_at >= :since
                        """)
                .param("since", Timestamp.from(since))
                .query((rs, row) -> new RejectionCounts(rs.getLong("messages_read"), rs.getLong("first_rejected"),
                        rs.getLong("recovered"), rs.getLong("final_rejected")))
                .single();
    }

    @Override
    public void record(LlmCall call) {
        jdbc.sql("""
                        insert into llm_call (message_id, attempt, model, prompt_version, input_hash, output_hash,
                                              input_chars, output_chars, latency_ms, outcome, error_messages,
                                              input_tokens, output_tokens)
                        values (:messageId, :attempt, :model, :promptVersion, :inputHash, cast(:outputHash as text),
                                :inputChars, cast(:outputChars as int), :latencyMs, :outcome, :errors,
                                cast(:inputTokens as int), cast(:outputTokens as int))
                        """)
                .param("messageId", call.messageId())
                .param("attempt", call.attempt())
                .param("model", call.model())
                .param("promptVersion", call.promptVersion())
                .param("inputHash", call.inputHash())
                .param("outputHash", call.outputHash())
                .param("inputChars", call.inputChars())
                .param("outputChars", call.outputChars())
                .param("latencyMs", call.latencyMs())
                .param("outcome", call.outcome().name().toLowerCase(java.util.Locale.ROOT))
                .param("errors", String.join("\n", call.errors()))
                .param("inputTokens", call.inputTokens())
                .param("outputTokens", call.outputTokens())
                .update();
    }
}
