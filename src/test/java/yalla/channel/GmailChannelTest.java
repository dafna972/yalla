package yalla.channel;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import yalla.channel.gmail.GmailChannel;
import yalla.channel.gmail.GmailSimulator;
import yalla.channel.gmail.SenderCheck;
import yalla.outbox.Channel.Lookup;
import yalla.outbox.Channel.SendResult;

class GmailChannelTest {

    GmailSimulator gmail;
    GmailChannel channel;

    @BeforeEach
    void setUp() {
        gmail = new GmailSimulator();
        SenderCheck senderCheck = new SenderCheck(
                Set.of("parent.a@example.com", "Parent.B@example.com"), "mx.google.com");
        channel = new GmailChannel(gmail, senderCheck, 0);
    }

    @Test
    void acceptsVerifiedHebrewMailFromAnAdult() {
        gmail.deliver(Fixtures.gmail("adult-text"));

        InboundMessage message = onlyAccepted(channel.poll());

        assertThat(message.sender()).isEqualTo("parent.a@example.com");
        assertThat(message.subject()).isEqualTo("Fwd: אסיפת הורים");
        assertThat(message.text()).contains("אסיפת הורים ביום שלישי");
        assertThat(message.externalId()).isEqualTo("msg-0001");
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({
            "stranger,            sender not on the allowlist",
            "forged-from,         no DKIM pass aligned with the From domain",
            "dkim-other-domain,   no DKIM pass aligned with the From domain",
            "planted-auth-header, no DKIM pass aligned with the From domain",
    })
    void rejectsMailThatIsNotVerifiablyFromAnAdult(String fixture, String reason) {
        gmail.deliver(Fixtures.gmail(fixture));

        assertThat(channel.poll()).singleElement()
                .isInstanceOfSatisfying(InboundResult.Rejected.class, r -> assertThat(r.reason()).isEqualTo(reason));
    }

    @Test
    void decodesHebrewSentAsWindows1255() {
        gmail.deliver(Fixtures.gmail("windows-1255"));

        assertThat(onlyAccepted(channel.poll()).text()).isEqualTo("מחר יום חופש. הגן סגור.");
    }

    @Test
    void keepsTextAndAttachmentsOfAForwardedVoiceNote() {
        gmail.deliver(Fixtures.gmail("voice-note"));

        InboundMessage message = onlyAccepted(channel.poll());

        assertThat(message.text()).isEqualTo("שלחתי הקלטה מקבוצת הגן");
        assertThat(message.attachments())
                .extracting(InboundMessage.Attachment::filename, InboundMessage.Attachment::mimeType)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("voice-note.ogg", "audio/ogg"),
                        org.assertj.core.groups.Tuple.tuple("notice.jpg", "image/jpeg"));
    }

    @Test
    void eachPollReturnsOnlyNewMail() {
        gmail.deliver(Fixtures.gmail("adult-text"));
        assertThat(channel.poll()).hasSize(1);

        assertThat(channel.poll()).isEmpty();

        gmail.deliver(Fixtures.gmail("windows-1255"));
        assertThat(channel.poll()).hasSize(1);
    }

    @Test
    void anApprovalReplyArrivesInTheRequestsThread() {
        SendResult result = channel.send("yalla-action-7", """
                {"to":["parent.b@example.com"],"subject":"אישור נדרש","body":"לשלוח?"}""");
        String requestThread = gmail.findSentByMessageId("<yalla-action-7@yalla.local>").orElseThrow().threadId();

        gmail.deliver(Fixtures.gmail("approval-reply"));

        assertThat(result).isInstanceOf(SendResult.Sent.class);
        InboundMessage reply = onlyAccepted(channel.poll());
        assertThat(reply.threadId()).isEqualTo(requestThread);
        assertThat(reply.text()).isEqualTo("כן");
    }

    @Test
    void lookupFindsSentMailByIdempotencyKey() {
        assertThat(channel.lookup("yalla-action-1")).isInstanceOf(Lookup.NotFound.class);

        channel.send("yalla-action-1", """
                {"to":["parent.a@example.com"],"subject":"Weekly summary","body":"Test summary"}""");

        assertThat(channel.lookup("yalla-action-1")).isInstanceOf(Lookup.Found.class);
        assertThat(channel.lookup("yalla-action-2")).isInstanceOf(Lookup.NotFound.class);
    }

    private static InboundMessage onlyAccepted(List<InboundResult> results) {
        assertThat(results).singleElement().isInstanceOf(InboundResult.Accepted.class);
        return ((InboundResult.Accepted) results.getFirst()).message();
    }
}
