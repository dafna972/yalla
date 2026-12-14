package yalla.channel.gmail;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * An in-memory Gmail mailbox for local runs and tests. Incoming mail is delivered
 * as Gmail API JSON (synthetic fixtures), and it behaves like Gmail where Yalla
 * relies on it: a history cursor, Sent searchable by Message-ID, and a reply
 * joining the thread of the message it answers.
 */
public class GmailSimulator implements GmailApi {

    private final Map<String, GmailMessage> inbox = new LinkedHashMap<>();
    private final List<Delivered> deliveries = new ArrayList<>();
    private final Map<String, SentMail> sentByMessageId = new LinkedHashMap<>();
    private final List<OutgoingMail> sentMail = new ArrayList<>();
    private long historyId = 1000;

    private record Delivered(long historyId, String messageId) {
    }

    /** A message arrives in Yalla's mailbox. */
    public synchronized void deliver(String gmailJson) {
        GmailMessage message = GmailJson.parse(gmailJson);
        String threadId = message.header("In-Reply-To")
                .map(sentByMessageId::get)
                .map(SentMail::threadId)
                .orElse(message.threadId());
        GmailMessage stored = new GmailMessage(message.id(), threadId, message.headers(),
                message.textBody(), message.attachments(), message.receivedAt());
        inbox.put(stored.id(), stored);
        deliveries.add(new Delivered(++historyId, stored.id()));
    }

    @Override
    public synchronized History history(long afterHistoryId) {
        List<String> ids = deliveries.stream()
                .filter(d -> d.historyId() > afterHistoryId)
                .map(Delivered::messageId)
                .toList();
        return new History(ids, historyId);
    }

    @Override
    public synchronized GmailMessage getMessage(String id) {
        GmailMessage message = inbox.get(id);
        if (message == null) {
            throw new IllegalArgumentException("404: no message " + id);
        }
        return message;
    }

    @Override
    public synchronized SentMail send(OutgoingMail mail) {
        int n = sentMail.size() + 1;
        String threadId = mail.threadId() != null ? mail.threadId() : "thread-sent-" + n;
        SentMail sent = new SentMail("sent-" + n, threadId);
        sentMail.add(mail);
        sentByMessageId.put(mail.messageIdHeader(), sent);
        return sent;
    }

    @Override
    public synchronized Optional<SentMail> findSentByMessageId(String messageIdHeader) {
        return Optional.ofNullable(sentByMessageId.get(messageIdHeader));
    }

    /** Everything sent so far, in order: what the recipients actually received. */
    public synchronized List<OutgoingMail> sentMail() {
        return List.copyOf(sentMail);
    }
}
