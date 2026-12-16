package yalla.approval;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class CommandsTest {

    @ParameterizedTest
    @ValueSource(strings = {"עצור הכל", "STOP ALL", "stop all", "  STOP ALL.  ", "‏עצור הכל"})
    void stopWordsAreRecognized(String text) {
        assertThat(Commands.control(text)).contains(Commands.Control.STOP);
    }

    @ParameterizedTest
    @ValueSource(strings = {"המשך", "RESUME", "resume!"})
    void resumeWordsAreRecognized(String text) {
        assertThat(Commands.control(text)).contains(Commands.Control.RESUME);
    }

    @ParameterizedTest
    @ValueSource(strings = {"STOP ALL, please", "please stop all the reminders", "עצור", "", "stop"})
    void stopIsOnlyTheExactWord(String text) {
        assertThat(Commands.control(text)).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"כן", "approve", "Approve."})
    void approveWords(String text) {
        assertThat(Commands.reply(text)).contains(Commands.Reply.APPROVE);
    }

    @ParameterizedTest
    @ValueSource(strings = {"לא", "reject"})
    void rejectWords(String text) {
        assertThat(Commands.reply(text)).contains(Commands.Reply.REJECT);
    }

    @ParameterizedTest
    @ValueSource(strings = {"בטל", "cancel"})
    void cancelWords(String text) {
        assertThat(Commands.reply(text)).contains(Commands.Reply.CANCEL);
    }

    @ParameterizedTest
    @ValueSource(strings = {"כן, תשלחי את זה", "yes please", "לא בטוח", ""})
    void anythingElseIsNotADecision(String text) {
        assertThat(Commands.reply(text)).isEmpty();
    }

    @Test
    void aNullMessageIsNotACommand() {
        assertThat(Commands.control(null)).isEmpty();
        assertThat(Commands.reply(null)).isEmpty();
    }
}
