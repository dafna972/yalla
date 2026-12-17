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
 */
public record LlmCall(String messageId, int attempt, String model, String promptVersion,
                      String inputHash, String outputHash, int inputChars, Integer outputChars,
                      long latencyMs, Outcome outcome, List<String> errors) {

    public enum Outcome { OK, REJECTED, ERROR }

    public LlmCall {
        errors = List.copyOf(errors);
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
