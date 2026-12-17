package yalla.extract;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;

/**
 * One model call, as lineage (ADR 0021). It holds hashes, sizes, timing and the parser's error
 * messages. It never holds the message, the prompt or the model's output.
 *
 * @param messageId     the channel's message ID, so a decision can be joined to its calls later
 * @param attempt       1 for the first call, 2 for the retry (ADR 0017)
 * @param model         the model ID the reader was given
 * @param promptVersion {@link QuarantinedReader#PROMPT_VERSION}
 * @param inputHash     hash of the instructions and the content that were sent
 * @param outputHash    hash of the output, or null when the call failed
 * @param errors        the parser's messages, cleaned as the retry cleans them
 * @param inputTokens   the provider's input token count, or null when it reported none
 * @param outputTokens  the provider's output token count, or null when it reported none
 */
public record LlmCall(String messageId, int attempt, String model, String promptVersion,
                      String inputHash, String outputHash, int inputChars, Integer outputChars,
                      long latencyMs, Outcome outcome, List<String> errors, Integer inputTokens, Integer outputTokens) {

    public enum Outcome { OK, REJECTED, ERROR }

    public LlmCall {
        errors = List.copyOf(errors);
    }

    /** A call with no token counts, as before the provider reported them. */
    public LlmCall(String messageId, int attempt, String model, String promptVersion, String inputHash,
                   String outputHash, int inputChars, Integer outputChars, long latencyMs, Outcome outcome,
                   List<String> errors) {
        this(messageId, attempt, model, promptVersion, inputHash, outputHash, inputChars, outputChars, latencyMs,
                outcome, errors, null, null);
    }

    public static String hash(String text) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
