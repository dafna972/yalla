package yalla.channel;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import yalla.channel.calendar.CalendarApi;
import yalla.channel.calendar.CalendarChannel;
import yalla.channel.calendar.CalendarSimulator;
import yalla.channel.gmail.GmailApi;
import yalla.channel.gmail.GmailChannel;
import yalla.channel.gmail.GmailMessage;
import yalla.channel.gmail.GmailSimulator;
import yalla.channel.gmail.SenderCheck;
import yalla.outbox.Dispatcher;
import yalla.outbox.OutboxStore;
import yalla.outbox.RecipientGuard;

/**
 * The real channels behind the real outbox: a timeout after Google acted must not
 * send a second email or create a second event.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@Testcontainers
class ChannelOutboxTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    @Autowired
    OutboxStore store;

    @Autowired
    JdbcClient jdbc;

    GmailSimulator gmail;
    CalendarSimulator calendar;
    boolean timeOutAfterActing;
    Dispatcher dispatcher;

    @BeforeEach
    void setUp() {
        jdbc.sql("truncate outbox_action").update();
        gmail = new GmailSimulator();
        calendar = new CalendarSimulator();
        timeOutAfterActing = false;
        dispatcher = new Dispatcher(store, List.of(
                new GmailChannel(new TimingOutGmail(), new SenderCheck(Set.of(), "mx.google.com"), 0),
                new CalendarChannel(new TimingOutCalendar(), "family-calendar")),
                new RecipientGuard("parent.a@example.com,parent.b@example.com"));
    }

    @Test
    void emailThatTimedOutAfterSendingIsNotSentAgain() {
        long id = store.addApproved(GmailChannel.NAME, """
                {"to":["parent.a@example.com"],"subject":"Weekly summary","body":"Test summary"}""");
        timeOutAfterActing = true;

        dispatcher.dispatch(id);
        assertThat(status(id)).isEqualTo("UNKNOWN");

        timeOutAfterActing = false;
        dispatcher.recover(Duration.ofMinutes(5));
        dispatcher.dispatch(id);

        assertThat(status(id)).isEqualTo("SENT");
        assertThat(gmail.sentMail()).hasSize(1);
    }

    @Test
    void eventThatTimedOutAfterCreationIsNotCreatedAgain() {
        long id = store.addApproved(CalendarChannel.NAME, CalendarChannelTest.EVENT);
        timeOutAfterActing = true;

        dispatcher.dispatch(id);
        assertThat(status(id)).isEqualTo("UNKNOWN");

        timeOutAfterActing = false;
        dispatcher.recover(Duration.ofMinutes(5));
        dispatcher.dispatch(id);

        assertThat(status(id)).isEqualTo("SENT");
        assertThat(calendar.eventCount()).isEqualTo(1);
    }

    private String status(long id) {
        return jdbc.sql("select status from outbox_action where id = ?").param(id).query(String.class).single();
    }

    /** Gmail sends the mail, then the response is lost. */
    private class TimingOutGmail implements GmailApi {
        public History history(long afterHistoryId) {
            return gmail.history(afterHistoryId);
        }

        public GmailMessage getMessage(String id) {
            return gmail.getMessage(id);
        }

        public SentMail send(OutgoingMail mail) {
            SentMail sent = gmail.send(mail);
            if (timeOutAfterActing) {
                throw new RuntimeException("simulated read timeout");
            }
            return sent;
        }

        public Optional<SentMail> findSentByMessageId(String messageIdHeader) {
            return gmail.findSentByMessageId(messageIdHeader);
        }
    }

    /** Calendar creates the event, then the response is lost. */
    private class TimingOutCalendar implements CalendarApi {
        public boolean insertEvent(String calendarId, CalendarEvent event) {
            boolean created = calendar.insertEvent(calendarId, event);
            if (timeOutAfterActing) {
                throw new RuntimeException("simulated read timeout");
            }
            return created;
        }

        public Optional<CalendarEvent> getEvent(String calendarId, String eventId) {
            return calendar.getEvent(calendarId, eventId);
        }
    }
}
