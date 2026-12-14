package yalla.channel.gmail;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import yalla.channel.InboundMessage.Attachment;

/**
 * A Gmail message as Yalla needs it. Headers keep their original order, which
 * matters: the topmost Authentication-Results header is the one our own receiving
 * server added.
 */
public record GmailMessage(
        String id,
        String threadId,
        List<Header> headers,
        String textBody,
        List<Attachment> attachments,
        Instant receivedAt) {

    public record Header(String name, String value) {
    }

    /** The first header with this name, case-insensitive. */
    public Optional<String> header(String name) {
        return headers.stream()
                .filter(h -> h.name().equalsIgnoreCase(name))
                .map(Header::value)
                .findFirst();
    }

    public long count(String headerName) {
        return headers.stream().filter(h -> h.name().equalsIgnoreCase(headerName)).count();
    }
}
