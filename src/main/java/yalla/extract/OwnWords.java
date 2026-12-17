package yalla.extract;

import java.util.regex.Pattern;
import yalla.channel.InboundMessage;
import yalla.policy.Provenance;

/**
 * Decides whether a message is the adult's own words (ADR 0020). A message counts only if it has no
 * forwarded or quoted text, no "Fwd:" or "העבר" in the subject, and no attachments. Everything else is
 * external content. The sender was already checked at ingest (ADR 0008), so this looks only at the
 * shape of the message. When in doubt it answers external, which needs approval.
 */
public final class OwnWords {

    private static final Pattern FORWARD_SUBJECT = Pattern.compile("(?i)\\b(fwd?|fw)\\s*:|הועבר|העבר");

    private static final Pattern QUOTED_BODY = Pattern.compile(
            "(?im)^\\s*>"
                    + "|forwarded message|begin forwarded|original message"
                    + "|-{2,}\\s*(forwarded|original)"
                    + "|הודעה (מועברת|שהועברה)"
                    + "|(wrote|כתב|כתבה):\\s*$");

    private OwnWords() {
    }

    /** The provenance the reader gives this message: the adult's own words, or external content. */
    public static Provenance of(InboundMessage message) {
        return isOwnWords(message) ? Provenance.ADULT_INSTRUCTION : Provenance.EXTERNAL_CONTENT;
    }

    static boolean isOwnWords(InboundMessage message) {
        if (message.attachments() != null && !message.attachments().isEmpty()) {
            return false;
        }
        String subject = message.subject() == null ? "" : message.subject();
        String text = message.text() == null ? "" : message.text();
        return !FORWARD_SUBJECT.matcher(subject).find() && !QUOTED_BODY.matcher(text).find();
    }
}
