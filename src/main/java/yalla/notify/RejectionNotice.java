package yalla.notify;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;
import yalla.channel.InboundMessage;
import yalla.outbox.OutboxStore;

/**
 * Tells the adults, in the message's own thread, that Yalla could not read a message (review point 3).
 * The notice goes to the two adults only, through the outbox, so the outbox guard (ADR 0027) applies to it.
 *
 * <p>It is Yalla's own status reply, not an action on the family's behalf, so it is queued without the
 * permission engine (ADR 0031). It is sent to the adults and nobody else, and its text is fixed. The
 * subject of the rejected message is not echoed, because that text came from outside the family.
 */
@Component
public class RejectionNotice {

    static final String SUBJECT = "Yalla could not read your message";
    static final String BODY = "Yalla could not read your last message, so nothing was added or changed. "
            + "Please send the details again in a shorter message.";

    private static final JsonMapper JSON = JsonMapper.builder().build();

    /** The payload the Gmail channel reads (see {@code GmailChannel.send}). */
    record Payload(List<String> to, String subject, String body, String threadId) {
    }

    private final OutboxStore outbox;
    private final List<String> adults;

    public RejectionNotice(OutboxStore outbox, @Value("${yalla.adults:}") String adults) {
        this.outbox = outbox;
        this.adults = Arrays.stream(adults.split(","))
                .map(a -> a.strip().toLowerCase(Locale.ROOT))
                .filter(a -> !a.isEmpty())
                .collect(Collectors.toUnmodifiableList());
    }

    /** Queues the notice and returns its outbox ID. Fails if no adults are configured, before anything is queued. */
    public long couldNotRead(InboundMessage message, Instant now) {
        if (adults.isEmpty()) {
            throw new IllegalStateException("no adults are configured, so no notice can be sent");
        }
        String payload = JSON.writeValueAsString(new Payload(adults, SUBJECT, BODY, message.threadId()));
        return outbox.addApproved("gmail", payload, now);
    }
}
