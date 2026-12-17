package yalla.notify;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import yalla.channel.InboundMessage;
import yalla.outbox.Channel;
import yalla.outbox.Dispatcher;
import yalla.outbox.OutboxStore;
import yalla.outbox.RecipientGuard;

/** The rejection notice, through the outbox and the guard, against real Postgres (ADR 0031). */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = "yalla.adults=parent.a@example.com,parent.b@example.com")
@Testcontainers
class RejectionNoticeTest {

    static final Instant T0 = Instant.parse("2026-12-17T10:00:00Z");

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    @Autowired
    RejectionNotice notice;

    @Autowired
    OutboxStore outbox;

    @Autowired
    JdbcClient jdbc;

    @BeforeEach
    void clearTables() {
        jdbc.sql("truncate outbox_action restart identity cascade").update();
    }

    @Test
    void theNoticeReachesBothAdultsInTheMessagesThread() {
        var sent = new CopyOnWriteArrayList<String>();
        Channel gmail = new RecordingGmail(sent);
        long id = notice.couldNotRead(message(), T0);

        boolean ok = new Dispatcher(outbox, List.of(gmail), new RecipientGuard("parent.a@example.com,parent.b@example.com"))
                .dispatch(id);

        assertThat(ok).isTrue();
        assertThat(sent).hasSize(1);
        assertThat(sent.get(0)).contains("\"to\": [\"parent.a@example.com\", \"parent.b@example.com\"]")
                .contains("\"threadId\": \"thread-1\"")
                .contains(RejectionNotice.SUBJECT)
                .doesNotContain("Example subject from the rejected message");
    }

    @Test
    void theNoticeIsQueuedAsApprovedBecauseItIsAnInternalStatusReply() {
        long id = notice.couldNotRead(message(), T0);

        assertThat(jdbc.sql("select status from outbox_action where id = :id").param("id", id)
                .query(String.class).single()).isEqualTo("APPROVED");
    }

    private static InboundMessage message() {
        return new InboundMessage("gmail", "msg-1", "thread-1", "parent.a@example.com",
                "Example subject from the rejected message", "Example body", List.of(), T0);
    }

    static final class RecordingGmail implements Channel {
        private final List<String> sent;

        RecordingGmail(List<String> sent) {
            this.sent = sent;
        }

        @Override
        public String name() {
            return "gmail";
        }

        @Override
        public SendResult send(String idempotencyKey, String payload) {
            sent.add(payload);
            return new SendResult.Sent("ref-" + idempotencyKey);
        }

        @Override
        public Lookup lookup(String idempotencyKey) {
            return new Lookup.NotFound();
        }
    }
}
