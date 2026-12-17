package yalla.approval;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;
import yalla.channel.InboundMessage;
import yalla.extract.Extraction;
import yalla.outbox.OutboxStore;
import yalla.policy.ProposedAction;

/**
 * Writes the email that asks the adults to decide an approval request (ADR 0019, ADR 0034). The email says
 * who sent the message, what Yalla proposes, the words it came from, and what it did not do. It goes to the
 * adults only, through the outbox, and in a new thread. The request is bound to that thread when the email
 * is sent, so the adults decide in the thread the email starts.
 */
@Component
public class ApprovalRequests {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    /** The payload the Gmail channel reads (see {@code GmailChannel.send}). A null thread means a new thread. */
    record Payload(List<String> to, String subject, String body, String threadId) {
    }

    private final OutboxStore outbox;
    private final List<String> adults;

    public ApprovalRequests(OutboxStore outbox, @Value("${yalla.adults:}") String adults) {
        this.outbox = outbox;
        this.adults = Arrays.stream(adults.split(","))
                .map(a -> a.strip().toLowerCase(Locale.ROOT))
                .filter(a -> !a.isEmpty())
                .collect(Collectors.toUnmodifiableList());
    }

    /**
     * Queues the request email for {@code requestId}. {@code notDone} lists the candidate actions the planner
     * dropped from the same message, so the adults can see what Yalla did not act on.
     */
    public long ask(long requestId, InboundMessage message, Extraction.CandidateAction candidate,
                    ProposedAction action, List<String> notDone, Instant now) {
        if (adults.isEmpty()) {
            throw new IllegalStateException("no adults are configured, so no approval request can be sent");
        }
        String body = """
                Yalla needs a decision before it acts.

                Message from: %s
                Proposed action: %s
                Yalla's description: %s
                Words it came from: "%s"
                Recipient domain: none (this action names no recipient)
                Not done from this message: %s

                Reply APPROVE or REJECT in this thread. Request %d.
                """.formatted(message.sender(), action.type(), candidate.description().value(),
                candidate.source().value(), notDone.isEmpty() ? "nothing" : String.join(", ", notDone), requestId);
        String payload = JSON.writeValueAsString(new Payload(adults,
                "Yalla needs a decision: request " + requestId, body, null));
        return outbox.addRequestEmail("gmail", payload, now, requestId);
    }
}
