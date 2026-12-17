package yalla.channel.gmail;

import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import yalla.channel.InboundMessage;
import yalla.channel.InboundResult;
import yalla.outbox.Channel;

/**
 * Yalla's mailbox as a channel. Inbound: polls for new mail and keeps only verified
 * mail from the adults. Outbound: sends through the outbox, with the action's
 * idempotency key as the Message-ID, so a send whose outcome is unknown can be
 * found in Sent instead of being sent twice.
 */
public class GmailChannel implements Channel {

    public static final String NAME = "gmail";
    private static final Logger log = LoggerFactory.getLogger(GmailChannel.class);
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final GmailApi api;
    private final SenderCheck senderCheck;
    private long lastHistoryId;

    public GmailChannel(GmailApi api, SenderCheck senderCheck, long startHistoryId) {
        this.api = api;
        this.senderCheck = senderCheck;
        this.lastHistoryId = startHistoryId;
    }

    @Override
    public String name() {
        return NAME;
    }

    /** Fetches mail that arrived since the last poll. Rejected mail is logged and never processed. */
    public List<InboundResult> poll() {
        GmailApi.History history = api.history(lastHistoryId);
        List<InboundResult> results = new ArrayList<>();
        for (String id : history.messageIds()) {
            results.add(toResult(api.getMessage(id)));
        }
        lastHistoryId = history.latestHistoryId();
        return results;
    }

    private InboundResult toResult(GmailMessage message) {
        return switch (senderCheck.check(message)) {
            case SenderCheck.Verdict.Verified verified -> new InboundResult.Accepted(new InboundMessage(
                    NAME,
                    message.id(),
                    message.threadId(),
                    verified.address(),
                    message.header("Subject").orElse(""),
                    message.textBody(),
                    message.attachments(),
                    message.receivedAt()));
            case SenderCheck.Verdict.Rejected rejected -> {
                log.warn("Ignored Gmail message {}: {}", message.id(), rejected.reason());
                yield new InboundResult.Rejected(message.id(), rejected.reason());
            }
        };
    }

    /** Payload: {"to": [...], "subject": "...", "body": "...", "threadId": optional}. */
    @Override
    public SendResult send(String idempotencyKey, String payload) {
        JsonNode p = JSON.readTree(payload);
        List<String> to = new ArrayList<>();
        p.path("to").forEach(t -> to.add(t.asString()));
        String threadId = p.hasNonNull("threadId") ? p.path("threadId").asString() : null;

        GmailApi.SentMail sent = api.send(new GmailApi.OutgoingMail(
                messageIdHeader(idempotencyKey), to, p.path("subject").asString(), p.path("body").asString(), threadId));
        return new SendResult.Sent(sent.id(), sent.threadId());
    }

    @Override
    public Lookup lookup(String idempotencyKey) {
        return api.findSentByMessageId(messageIdHeader(idempotencyKey))
                .<Lookup>map(sent -> new Lookup.Found(sent.id()))
                .orElseGet(Lookup.NotFound::new);
    }

    /** The same key always gives the same Message-ID. Whether Gmail keeps it unchanged is open item 9. */
    static String messageIdHeader(String idempotencyKey) {
        return "<" + idempotencyKey + "@yalla.local>";
    }
}
