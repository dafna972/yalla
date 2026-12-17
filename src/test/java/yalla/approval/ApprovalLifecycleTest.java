package yalla.approval;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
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
import yalla.approval.ApprovalService.Submission;
import yalla.channel.InboundMessage;
import yalla.outbox.Channel;
import yalla.outbox.Dispatcher;
import yalla.outbox.OutboxStore;
import yalla.outbox.RecipientGuard;
import yalla.policy.ActionType;
import yalla.policy.Outcome;
import yalla.policy.Provenance;
import yalla.policy.ProposedAction;
import yalla.policy.RecipientClass;
import yalla.policy.Reversibility;
import yalla.policy.Sensitivity;

/**
 * The approval lifecycle against real Postgres (spec §7, §12, milestone 6). Times are passed
 * in, so the 24-hour expiry, the 5-minute cancel window and the 1-hour stale rule are tested
 * without waiting.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = "yalla.adults=parent.a@example.com,parent.b@example.com")
@Testcontainers
class ApprovalLifecycleTest {

    static final Instant T0 = Instant.parse("2026-12-16T10:00:00Z");
    static final String ADULT_A = "parent.a@example.com";
    static final String ADULT_B = "parent.b@example.com";
    static final String STRANGER = "stranger@example.org";

    /** Leaves the family: gets a cancel window after approval. */
    static final ProposedAction EXTERNAL_EMAIL = new ProposedAction(ActionType.SEND_EMAIL,
            RecipientClass.NEW_EXTERNAL, Sensitivity.NORMAL, Provenance.ADULT_INSTRUCTION, Reversibility.IRREVERSIBLE);
    /** Needs approval but doesn't leave the family. */
    static final ProposedAction DELETE_EVENT = new ProposedAction(ActionType.DELETE_EVENT,
            RecipientClass.NONE, Sensitivity.NORMAL, Provenance.ADULT_INSTRUCTION, Reversibility.REVERSIBLE);
    /** Autonomous: an email to an adult. */
    static final ProposedAction INTERNAL_EMAIL = new ProposedAction(ActionType.SEND_EMAIL,
            RecipientClass.INTERNAL, Sensitivity.NORMAL, Provenance.ADULT_INSTRUCTION, Reversibility.REVERSIBLE);
    static final ProposedAction PAYMENT = new ProposedAction(ActionType.PAYMENT,
            RecipientClass.NONE, Sensitivity.NORMAL, Provenance.ADULT_INSTRUCTION, Reversibility.IRREVERSIBLE);

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    @Autowired
    ApprovalService approvals;

    @Autowired
    OutboxStore outbox;

    @Autowired
    JdbcClient jdbc;

    FakeChannel channel;
    Dispatcher dispatcher;
    int counter;

    @BeforeEach
    void setUp() {
        jdbc.sql("truncate outbox_action").update();
        jdbc.sql("update family_control set paused = false, changed_by = null, changed_at = null where id = 1").update();
        channel = new FakeChannel();
        dispatcher = new Dispatcher(outbox, List.of(channel), new RecipientGuard(""));
    }

    @Test
    void externalSendWaitsForItsCancelWindowThenDispatches() {
        String thread = newThread();
        long id = request(EXTERNAL_EMAIL, thread, T0);

        assertThat(handle(ADULT_A, thread, "כן", T0)).isEqualTo(Result.APPROVED);
        assertThat(status(id)).isEqualTo("CANCEL_WINDOW");
        assertThat(dispatcher.dispatch(id)).isFalse();

        approvals.tick(T0.plus(Duration.ofMinutes(5)).minusSeconds(1));
        assertThat(status(id)).isEqualTo("CANCEL_WINDOW");

        approvals.tick(T0.plus(Duration.ofMinutes(5)));
        assertThat(status(id)).isEqualTo("APPROVED");
        assertThat(dispatcher.dispatch(id)).isTrue();
        assertThat(channel.performed).hasSize(1);
    }

    @Test
    void cancelInsideTheWindowStopsTheSend() {
        String thread = newThread();
        long id = request(EXTERNAL_EMAIL, thread, T0);
        handle(ADULT_A, thread, "כן", T0);

        assertThat(handle(ADULT_B, thread, "בטל", T0.plus(Duration.ofMinutes(4)))).isEqualTo(Result.CANCELLED);
        approvals.tick(T0.plus(Duration.ofMinutes(10)));

        assertThat(status(id)).isEqualTo("CANCELLED");
        assertThat(decidedBy(id)).isEqualTo(ADULT_B);
        assertThat(dispatcher.dispatch(id)).isFalse();
        assertThat(channel.performed).isEmpty();
    }

    @Test
    void cancelAtTheEndOfTheWindowIsTooLate() {
        String thread = newThread();
        long id = request(EXTERNAL_EMAIL, thread, T0);
        handle(ADULT_A, thread, "כן", T0);

        assertThat(handle(ADULT_B, thread, "cancel", T0.plus(Duration.ofMinutes(5)))).isEqualTo(Result.REFUSED);
        approvals.tick(T0.plus(Duration.ofMinutes(5)));

        assertThat(status(id)).isEqualTo("APPROVED");
        assertThat(dispatcher.dispatch(id)).isTrue();
    }

    @Test
    void firstDecisionIsFinal() {
        String thread = newThread();
        long id = request(DELETE_EVENT, thread, T0);

        assertThat(handle(ADULT_A, thread, "כן", T0)).isEqualTo(Result.APPROVED);
        assertThat(handle(ADULT_B, thread, "לא", T0)).isEqualTo(Result.REFUSED);

        assertThat(status(id)).isEqualTo("APPROVED");
        assertThat(decidedBy(id)).isEqualTo(ADULT_A);
    }

    /** Both adults answer within the same instant. Exactly one decision may be recorded, every time. */
    @Test
    void bothAdultsAnsweringAtOnceRecordExactlyOneDecision() throws Exception {
        for (int round = 0; round < 25; round++) {
            String thread = newThread();
            long id = request(DELETE_EVENT, thread, T0);
            CyclicBarrier start = new CyclicBarrier(2);
            ExecutorService pool = Executors.newFixedThreadPool(2);
            try {
                Future<Result> a = pool.submit(answer(start, ADULT_A, thread, "כן"));
                Future<Result> b = pool.submit(answer(start, ADULT_B, thread, "לא"));
                Result ra = a.get(30, SECONDS);
                Result rb = b.get(30, SECONDS);

                boolean aDecided = ra == Result.APPROVED || ra == Result.REJECTED;
                boolean bDecided = rb == Result.APPROVED || rb == Result.REJECTED;
                assertThat(aDecided ^ bDecided).as("round %d: exactly one decision (%s, %s)", round, ra, rb).isTrue();
                assertThat(decidedBy(id)).as("round %d", round).isEqualTo(aDecided ? ADULT_A : ADULT_B);
            } finally {
                pool.shutdownNow();
            }
        }
    }

    @Test
    void approvalExpiresAfterTwentyFourHours() {
        String thread = newThread();
        long id = request(DELETE_EVENT, thread, T0);
        assertThat(handle(ADULT_A, thread, "כן", T0.plus(Duration.ofHours(24)).minusSeconds(1)))
                .isEqualTo(Result.APPROVED);

        String lateThread = newThread();
        long late = request(DELETE_EVENT, lateThread, T0);
        approvals.tick(T0.plus(Duration.ofHours(24)));

        assertThat(status(late)).isEqualTo("EXPIRED");
        assertThat(handle(ADULT_A, lateThread, "כן", T0.plus(Duration.ofHours(24)))).isEqualTo(Result.REFUSED);
        assertThat(status(id)).isEqualTo("APPROVED");
    }

    @Test
    void editingARequestInvalidatesAnEarlierApproval() {
        String oldThread = newThread();
        long id = request(DELETE_EVENT, oldThread, T0);
        String hashBefore = payloadHash(id);
        String newThread = newThread();

        assertThat(approvals.edit(id, payload("Changed"), newThread, T0.plusSeconds(60))).isTrue();

        assertThat(handle(ADULT_A, oldThread, "כן", T0.plusSeconds(120))).isEqualTo(Result.REFUSED);
        assertThat(status(id)).isEqualTo("AWAITING_APPROVAL");

        assertThat(handle(ADULT_A, newThread, "כן", T0.plusSeconds(180))).isEqualTo(Result.APPROVED);
        assertThat(approvedHash(id)).isEqualTo(payloadHash(id)).isNotEqualTo(hashBefore);
        assertThat(payloadText(id)).contains("Changed");
    }

    @Test
    void editingAfterApprovalIsRefused() {
        String thread = newThread();
        long id = request(DELETE_EVENT, thread, T0);
        handle(ADULT_A, thread, "כן", T0);

        assertThat(approvals.edit(id, payload("Other"), newThread(), T0.plusSeconds(60))).isFalse();
        assertThat(status(id)).isEqualTo("APPROVED");
        assertThat(payloadText(id)).doesNotContain("Other");
    }

    @Test
    void anApprovalWordOutsideItsThreadIsRefused() {
        String thread = newThread();
        long id = request(DELETE_EVENT, thread, T0);

        assertThat(handle(ADULT_A, "thread-some-other-mail", "כן", T0)).isEqualTo(Result.REFUSED);
        assertThat(status(id)).isEqualTo("AWAITING_APPROVAL");
    }

    @Test
    void strangersCannotDecideOrStop() {
        String thread = newThread();
        long id = request(DELETE_EVENT, thread, T0);

        assertThat(handle(STRANGER, thread, "כן", T0)).isEqualTo(Result.NOT_HANDLED);
        assertThat(handle(STRANGER, "thread-x", "STOP ALL", T0)).isEqualTo(Result.NOT_HANDLED);

        assertThat(status(id)).isEqualTo("AWAITING_APPROVAL");
        assertThat(outbox.isPaused()).isFalse();
    }

    /**
     * The stop pauses everything. On resume, approved outside-world sends older than an hour
     * go back for approval. Recent ones and autonomous ones go out.
     */
    @Test
    void emergencyStopHoldsSendsAndResumeRequeuesOnlyStaleApprovedRequests() {
        String staleThread = newThread();
        long stale = request(DELETE_EVENT, staleThread, T0);
        handle(ADULT_A, staleThread, "כן", T0);
        long autonomous = submitAutonomous(INTERNAL_EMAIL, T0);

        assertThat(handle(ADULT_A, newThread(), "עצור הכל", T0.plus(Duration.ofMinutes(10)))).isEqualTo(Result.PAUSED);
        assertThat(dispatcher.dispatch(stale)).isFalse();
        assertThat(dispatcher.dispatch(autonomous)).isFalse();

        String freshThread = newThread();
        long fresh = request(DELETE_EVENT, freshThread, T0.plus(Duration.ofMinutes(90)));
        handle(ADULT_B, freshThread, "כן", T0.plus(Duration.ofMinutes(90)));

        assertThat(handle(ADULT_B, newThread(), "המשך", T0.plus(Duration.ofHours(2)))).isEqualTo(Result.RESUMED);

        assertThat(status(stale)).isEqualTo("AWAITING_APPROVAL");
        assertThat(status(fresh)).isEqualTo("APPROVED");
        assertThat(status(autonomous)).isEqualTo("APPROVED");
        assertThat(outbox.isPaused()).isFalse();
        assertThat(dispatcher.dispatch(stale)).isFalse();
        assertThat(dispatcher.dispatch(fresh)).isTrue();
        assertThat(dispatcher.dispatch(autonomous)).isTrue();
        assertThat(channel.performed).hasSize(2);
    }

    @Test
    void aProhibitedActionIsNeverStored() {
        Submission submission = approvals.submit("fake", payload("Pay"), PAYMENT, newThread(), T0);

        assertThat(submission.outcome()).isEqualTo(Outcome.PROHIBITED);
        assertThat(submission.actionId()).isEmpty();
        assertThat(jdbc.sql("select count(*) from outbox_action").query(Long.class).single()).isZero();
    }

    // ---- helpers ----

    private String newThread() {
        return "thread-" + (++counter);
    }

    private long request(ProposedAction action, String thread, Instant now) {
        Submission submission = approvals.submit("fake", payload("Test request"), action, thread, now);
        assertThat(submission.outcome()).isEqualTo(Outcome.APPROVAL);
        return submission.actionId().orElseThrow();
    }

    private long submitAutonomous(ProposedAction action, Instant now) {
        Submission submission = approvals.submit("fake", payload("Test email"), action, newThread(), now);
        assertThat(submission.outcome()).isEqualTo(Outcome.AUTONOMOUS);
        return submission.actionId().orElseThrow();
    }

    private Result handle(String sender, String thread, String text, Instant at) {
        InboundMessage message = new InboundMessage("gmail", "msg-" + (++counter), thread, sender,
                "", text, List.of(), at);
        return approvals.handleMessage(message, at);
    }

    private Callable<Result> answer(CyclicBarrier start, String adult, String thread, String text) {
        return () -> {
            start.await();
            return handle(adult, thread, text, T0);
        };
    }

    private static String payload(String text) {
        return "{\"to\":\"050-000-0000\",\"text\":\"" + text + "\"}";
    }

    private String status(long id) {
        return jdbc.sql("select status from outbox_action where id = :id").param("id", id).query(String.class).single();
    }

    private String decidedBy(long id) {
        return jdbc.sql("select decided_by from outbox_action where id = :id").param("id", id).query(String.class).single();
    }

    private String payloadHash(long id) {
        return jdbc.sql("select payload_hash from outbox_action where id = :id").param("id", id).query(String.class).single();
    }

    private String approvedHash(long id) {
        return jdbc.sql("select approved_hash from outbox_action where id = :id").param("id", id).query(String.class).single();
    }

    private String payloadText(long id) {
        return jdbc.sql("select payload::text from outbox_action where id = :id").param("id", id).query(String.class).single();
    }

    static class FakeChannel implements Channel {

        final List<String> performed = new CopyOnWriteArrayList<>();

        @Override
        public String name() {
            return "fake";
        }

        @Override
        public SendResult send(String idempotencyKey, String payload) {
            performed.add(idempotencyKey);
            return new SendResult.Sent("ref-" + idempotencyKey);
        }

        @Override
        public Lookup lookup(String idempotencyKey) {
            return new Lookup.NotFound();
        }
    }
}
