package yalla.channel;

import java.time.Instant;
import java.util.List;

/**
 * A message from one of the adults, normalized so that the rest of Yalla doesn't
 * depend on which channel it came from.
 *
 * @param externalId the channel's own message ID, used to deduplicate
 * @param threadId   the channel's conversation ID; a reply to an approval request
 *                   arrives in the request's thread
 */
public record InboundMessage(
        String channel,
        String externalId,
        String threadId,
        String sender,
        String subject,
        String text,
        List<Attachment> attachments,
        Instant receivedAt) {

    /** An attached file, such as a photo or a voice note. Its content is fetched later by ID. */
    public record Attachment(String filename, String mimeType, String attachmentId, long size) {
    }
}
