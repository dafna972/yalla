package yalla.extract;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Writes each model call's lineage to {@code llm_call} (ADR 0021). Insert-only, so rows are never changed. */
@Repository
public class LlmCallStore implements LlmCallSink {

    private final JdbcClient jdbc;

    public LlmCallStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void record(LlmCall call) {
        jdbc.sql("""
                        insert into llm_call (message_id, attempt, model, prompt_version, input_hash, output_hash,
                                              input_chars, output_chars, latency_ms, outcome, error_messages)
                        values (:messageId, :attempt, :model, :promptVersion, :inputHash, cast(:outputHash as text),
                                :inputChars, cast(:outputChars as int), :latencyMs, :outcome, :errors)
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
                .update();
    }
}
