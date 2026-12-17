package yalla.approval;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;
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
import yalla.approval.ApprovalService.Result;
import yalla.channel.InboundMessage;
import yalla.extract.Extraction;
import yalla.extract.UntrustedText;
import yalla.outbox.Channel;
import yalla.outbox.Dispatcher;
import yalla.outbox.OutboxStore;
import yalla.outbox.RecipientGuard;
import yalla.planner.CandidateRouter;
import yalla.policy.ActionType;
import yalla.policy.Provenance;

/**
 * The approval request end to end (ADR 0034): the router asks, the request email goes out in its own thread,
 * the thread is bound on send, and only a reply in that thread decides. Against real Postgres.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = "yalla.adults=parent.a@example.com,parent.b@example.com")
@Testcontainers
class ApprovalSteeringTest {

    static final Instant T0 = Instant.parse("2026-12-17T10:00:00Z");
    static final String ADULT_A = "parent.a@example.com";
    static final String STRANGER = "stranger@example.org";
    static final String REQUEST_THREAD = "thread-request-1";

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    @Autowired
    CandidateRouter router;

    @Autowired
    ApprovalService approvals;

    @Autowired
    OutboxStore outbox;

    @Autowired
    JdbcClient jdbc;

    final List<String> sent = new CopyOnWriteArrayList<>();

    @BeforeEach
    void clearTables() {
        jdbc.sql("truncate planner_drop, outbox_action restart identity cascade").update();
        sent.clear();
    }

    @Test
    void theRequestIsBoundToTheThreadItsEmailStartsAndOnlyThatThreadCanDecideIt() {
        var message = new InboundMessage("gmail", "msg-steer-1", "thread-forwarded", "forwarder@example.org",
                "Fwd: Example", "Example body", List.of(), T0);
        var extraction = new Extraction(List.of(), List.of(new Extraction.Event(new UntrustedText("Example meeting"),
                LocalDate.of(2026, 12, 21), Optional.of(LocalTime.of(9, 30)), Optional.empty(),
                new UntrustedText("example"))), List.of(), List.of(
                new Extraction.CandidateAction(ActionType.CREATE_EVENT, new UntrustedText("Example meeting"),
                        new UntrustedText("Example meeting at nine thirty")),
                new Extraction.CandidateAction(ActionType.PAYMENT, new UntrustedText("example"),
                        new UntrustedText("example"))), Provenance.EXTERNAL_CONTENT);

        router.route(message, extraction, T0);

        long requestEmail = jdbc.sql("select id from outbox_action where request_for is not null")
                .query(Long.class).single();
        long request = jdbc.sql("select request_for from outbox_action where id = :id").param("id", requestEmail)
                .query(Long.class).single();
        assertThat(jdbc.sql("select thread_id from outbox_action where id = :id").param("id", request)
                .query(String.class).optional()).isEmpty();

        boolean dispatched = new Dispatcher(outbox, List.of(new ThreadingGmail(sent)),
                new RecipientGuard("parent.a@example.com,parent.b@example.com")).dispatch(requestEmail);

        assertThat(dispatched).isTrue();
        assertThat(sent).hasSize(1);
        assertThat(sent.get(0)).contains("Message from: forwarder@example.org")
                .contains("Words it came from: \\\"Example meeting at nine thirty\\\"")
                .contains("Not done from this message: PAYMENT")
                .contains("Reply APPROVE or REJECT in this thread. Request " + request + ".");
        assertThat(jdbc.sql("select thread_id from outbox_action where id = :id").param("id", request)
                .query(String.class).single()).isEqualTo(REQUEST_THREAD);

        var stranger = new InboundMessage("gmail", "reply-x", REQUEST_THREAD, STRANGER, "Re", "approve",
                List.of(), T0);
        assertThat(approvals.handleMessage(stranger, T0)).isEqualTo(Result.NOT_HANDLED);

        var elsewhere = new InboundMessage("gmail", "reply-y", "thread-forwarded", ADULT_A, "Re", "approve",
                List.of(), T0);
        assertThat(approvals.handleMessage(elsewhere, T0)).isEqualTo(Result.REFUSED);

        var inThread = new InboundMessage("gmail", "reply-z", REQUEST_THREAD, ADULT_A, "Re", "approve",
                List.of(), T0);
        assertThat(approvals.handleMessage(inThread, T0)).isEqualTo(Result.APPROVED);
    }

    /** Records each send and answers with the thread the request email started. */
    static final class ThreadingGmail implements Channel {
        private final List<String> sent;

        ThreadingGmail(List<String> sent) {
            this.sent = sent;
        }

        @Override
        public String name() {
            return "gmail";
        }

        @Override
        public SendResult send(String idempotencyKey, String payload) {
            sent.add(payload);
            return new SendResult.Sent("ref-" + idempotencyKey, REQUEST_THREAD);
        }

        @Override
        public Lookup lookup(String idempotencyKey) {
            return new Lookup.NotFound();
        }
    }
}
