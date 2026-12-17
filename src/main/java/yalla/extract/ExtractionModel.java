package yalla.extract;

import java.util.Optional;

/**
 * The LLM as the quarantined reader sees it: text in, text out. There is deliberately
 * no way to pass tools, so content that tricks the model still can't make it do anything;
 * the worst it can do is return wrong JSON, which the parser rejects.
 */
public interface ExtractionModel {

    /**
     * @param instructions Yalla's own instructions
     * @param content      the untrusted message, already wrapped by {@link UntrustedText#quoted()}
     * @return the model's raw output, expected to be one JSON object
     */
    String extract(String instructions, String content);

    /**
     * The same call, with the token counts the provider reported (ADR 0021). A model that reports
     * no counts uses this default, and its lineage records the counts as empty.
     */
    default ModelReply reply(String instructions, String content) {
        return new ModelReply(extract(instructions, content), Optional.empty(), Optional.empty());
    }

    /** The raw output, and the input and output token counts if the provider reported them. */
    record ModelReply(String text, Optional<Long> inputTokens, Optional<Long> outputTokens) {
    }
}
