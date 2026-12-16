package yalla.approval;

import java.util.Locale;
import java.util.Optional;

/**
 * Recognizes the exact words an adult uses to decide, cancel, stop or resume. Plain code,
 * run before any LLM call (spec §7). The whole message must be the word: "STOP ALL, please"
 * is not a stop.
 */
public final class Commands {

    public enum Control { STOP, RESUME }

    public enum Reply { APPROVE, REJECT, CANCEL }

    private Commands() {
    }

    public static Optional<Control> control(String text) {
        return switch (normalize(text)) {
            case "עצור הכל", "stop all" -> Optional.of(Control.STOP);
            case "המשך", "resume" -> Optional.of(Control.RESUME);
            default -> Optional.empty();
        };
    }

    public static Optional<Reply> reply(String text) {
        return switch (normalize(text)) {
            case "כן", "approve" -> Optional.of(Reply.APPROVE);
            case "לא", "reject" -> Optional.of(Reply.REJECT);
            case "בטל", "cancel" -> Optional.of(Reply.CANCEL);
            default -> Optional.empty();
        };
    }

    /** Trims, drops bidi control marks that mail clients add, a trailing full stop or bang, and case. */
    static String normalize(String text) {
        if (text == null) {
            return "";
        }
        return text.replaceAll("[\\u200E\\u200F\\u202A-\\u202E]", "")
                .strip()
                .replaceAll("[.!]+$", "")
                .strip()
                .toLowerCase(Locale.ROOT);
    }
}
