package yalla.extract;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import yalla.channel.InboundMessage;
import yalla.policy.Provenance;

class OwnWordsTest {

    static InboundMessage message(String subject, String text, List<InboundMessage.Attachment> attachments) {
        return new InboundMessage("gmail", "msg-own", "thread-own", "parent.a@example.com",
                subject, text, attachments, Instant.parse("2026-12-14T08:00:00Z"));
    }

    static InboundMessage direct(String subject, String text) {
        return message(subject, text, List.of());
    }

    @Test
    void aDirectMailIsTheAdultsOwnWords() {
        assertThat(OwnWords.of(direct("Tasks", "Please add milk to the shopping list."))).isEqualTo(Provenance.ADULT_INSTRUCTION);
    }

    @ParameterizedTest(name = "subject \"{0}\" is external")
    @CsvSource({"Fwd: school notice", "FW: notice", "fwd: lower case", "Re: Fwd: thread", "העבר: הודעה", "הועבר: הודעה"})
    void aForwardedSubjectIsExternal(String subject) {
        assertThat(OwnWords.of(direct(subject, "one line"))).isEqualTo(Provenance.EXTERNAL_CONTENT);
    }

    @Test
    void quotedLinesAreExternal() {
        String text = "Please add this.\n> The trip is on Tuesday.";

        assertThat(OwnWords.of(direct("Note", text))).isEqualTo(Provenance.EXTERNAL_CONTENT);
    }

    @Test
    void aForwardedBlockInTheBodyIsExternal() {
        String text = "Please add this.\n---------- Forwarded message ----------\nFrom: the school";

        assertThat(OwnWords.of(direct("Note", text))).isEqualTo(Provenance.EXTERNAL_CONTENT);
    }

    @Test
    void aReplyHeaderFollowedByQuotedTextIsExternal() {
        assertThat(OwnWords.of(direct("Note", "On Monday the school wrote:\nthe trip is cancelled")))
                .isEqualTo(Provenance.EXTERNAL_CONTENT);
        assertThat(OwnWords.of(direct("Note", "הכול בסדר\nהמורה כתבה:")))
                .isEqualTo(Provenance.EXTERNAL_CONTENT);
    }

    /** A note with any attachment is external, even when the note itself is the adult's. */
    @Test
    void anAttachmentMakesTheMessageExternal() {
        InboundMessage withPhoto = message("Photo", "Please add this to the calendar.",
                List.of(new InboundMessage.Attachment("notice.jpg", "image/jpeg", "att-1", 1200)));

        assertThat(OwnWords.of(withPhoto)).isEqualTo(Provenance.EXTERNAL_CONTENT);
    }

    /** A missing subject or body is not a forward. The sender check at ingest is what makes the words trusted. */
    @Test
    void aMissingSubjectOrBodyDoesNotMakeItExternal() {
        assertThat(OwnWords.of(message(null, null, List.of()))).isEqualTo(Provenance.ADULT_INSTRUCTION);
    }
}
