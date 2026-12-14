package yalla.channel.gmail;

import java.util.List;
import java.util.Optional;

/**
 * The few Gmail API calls Yalla makes, on its own mailbox. The real Google client
 * and the simulator both implement this, so everything above it (parsing, the
 * sender check, idempotency, reconciliation) is the same code in tests and production.
 */
public interface GmailApi {

    /** IDs of messages that arrived after {@code afterHistoryId}, like Gmail's history.list. */
    History history(long afterHistoryId);

    GmailMessage getMessage(String id);

    /** Sends a message; Gmail returns the new message's ID and thread. */
    SentMail send(OutgoingMail mail);

    /** Searches Sent for a Message-ID header, like the query {@code rfc822msgid:<id>}. */
    Optional<SentMail> findSentByMessageId(String messageIdHeader);

    record History(List<String> messageIds, long latestHistoryId) {
    }

    /**
     * @param messageIdHeader set by Yalla, so a lost send can be found again
     * @param threadId        the thread to reply in, or null for a new thread
     */
    record OutgoingMail(String messageIdHeader, List<String> to, String subject, String body, String threadId) {
    }

    record SentMail(String id, String threadId) {
    }
}
