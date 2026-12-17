package yalla.outbox;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class RecipientGuardTest {

    private final RecipientGuard guard = new RecipientGuard("parent.a@example.com, Parent.B@example.com");

    @Test
    void emailToBothAdultsMayGoAhead() {
        assertThat(guard.refusal("gmail", "{\"to\":[\"parent.a@example.com\",\"PARENT.B@example.com\"]}"))
                .isEmpty();
    }

    @Test
    void emailToAnyoneElseIsRefused() {
        assertThat(guard.refusal("gmail", "{\"to\":[\"parent.a@example.com\",\"stranger@example.org\"]}"))
                .hasValueSatisfying(reason -> assertThat(reason).contains("not one of the adults"));
    }

    @Test
    void emailWithNoRecipientsIsRefused() {
        assertThat(guard.refusal("gmail", "{\"to\":[]}")).isPresent();
        assertThat(guard.refusal("gmail", "{\"subject\":\"Hi\"}")).isPresent();
    }

    @Test
    void recipientAsAStringIsRefusedBecauseTheChannelWouldSendToNobody() {
        assertThat(guard.refusal("gmail", "{\"to\":\"parent.a@example.com\"}")).isPresent();
    }

    @Test
    void noAdultsConfiguredRefusesEveryGuardedSend() {
        assertThat(new RecipientGuard("").refusal("gmail", "{\"to\":[\"parent.a@example.com\"]}")).isPresent();
    }

    @Test
    void unguardedChannelsAreNotCheckedHere() {
        assertThat(guard.refusal("calendar", "{\"to\":\"050-000-0000\"}")).isEmpty();
    }
}
