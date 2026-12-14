package yalla.extract;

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
}
