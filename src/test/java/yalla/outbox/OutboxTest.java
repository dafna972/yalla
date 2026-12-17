package yalla.outbox;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Fault-injection tests for the outbox. A fake channel records every side effect it
 * performs, so each test can check the one thing that matters: no action is ever
 * performed twice, whatever crashes along the way.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@Testcontainers
class OutboxTest {

    private static final String PAYLOAD = "{\"to\":\"050-000-0000\",\"text\":\"Test reminder\"}";

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    @Autowired
    OutboxStore store;

    @Autowired
    JdbcClient jdbc;

    FakeChannel channel;
    Dispatcher dispatcher;

    @BeforeEach
    void setUp() {
        jdbc.sql("truncate outbox_action").update();
        channel = new FakeChannel();
        dispatcher = new Dispatcher(store, List.of(channel), new RecipientGuard(""));
    }

    @Test
    void sendsAnApprovedActionOnce() {
        long id = store.addApproved("fake", PAYLOAD);

        assertThat(dispatcher.dispatch(id)).isTrue();
        assertThat(dispatcher.dispatch(id)).isFalse();

        assertThat(status(id)).isEqualTo("SENT");
        assertThat(channel.performed).hasSize(1);
    }

    @Test
    void concurrentDispatchersSendOnlyOnce() {
        long id = store.addApproved("fake", PAYLOAD);

        try (ExecutorService dispatchers = Executors.newFixedThreadPool(8)) {
            for (int i = 0; i < 8; i++) {
                dispatchers.submit(() -> dispatcher.dispatch(id));
            }
        }

        assertThat(status(id)).isEqualTo("SENT");
        assertThat(channel.performed).hasSize(1);
    }

    @Test
    void crashAfterTheProviderActedIsReconciledWithoutResending() {
        long id = store.addApproved("fake", PAYLOAD);
        channel.mode = Mode.CRASH_AFTER_SENDING;
        assertThatThrownBy(() -> dispatcher.dispatch(id)).isInstanceOf(SimulatedCrash.class);
        assertThat(status(id)).isEqualTo("DISPATCHING");

        channel.mode = Mode.WORKING; // the app restarts
        dispatcher.recover(Duration.ZERO);

        assertThat(status(id)).isEqualTo("SENT");
        assertThat(dispatcher.dispatch(id)).isFalse();
        assertThat(channel.performed).hasSize(1);
    }

    @Test
    void crashBeforeTheProviderActedIsSentExactlyOnceAfterRecovery() {
        long id = store.addApproved("fake", PAYLOAD);
        channel.mode = Mode.CRASH_BEFORE_SENDING;
        assertThatThrownBy(() -> dispatcher.dispatch(id)).isInstanceOf(SimulatedCrash.class);

        channel.mode = Mode.WORKING;
        dispatcher.recover(Duration.ZERO);
        assertThat(status(id)).isEqualTo("APPROVED");
        dispatcher.dispatch(id);

        assertThat(status(id)).isEqualTo("SENT");
        assertThat(channel.performed).hasSize(1);
    }

    @Test
    void timeoutLeavesTheActionUnknownUntilTheProviderConfirms() {
        long id = store.addApproved("fake", PAYLOAD);
        channel.mode = Mode.TIME_OUT_AFTER_SENDING;

        dispatcher.dispatch(id);
        assertThat(status(id)).isEqualTo("UNKNOWN");
        assertThat(dispatcher.dispatch(id)).isFalse();

        channel.mode = Mode.WORKING;
        dispatcher.recover(Duration.ZERO);

        assertThat(status(id)).isEqualTo("SENT");
        assertThat(channel.performed).hasSize(1);
    }

    @Test
    void actionStaysUnknownWhenTheProviderCannotConfirm() {
        long id = store.addApproved("fake", PAYLOAD);
        channel.canLookUp = false;
        channel.mode = Mode.CRASH_AFTER_SENDING;
        assertThatThrownBy(() -> dispatcher.dispatch(id)).isInstanceOf(SimulatedCrash.class);

        channel.mode = Mode.WORKING;
        dispatcher.recover(Duration.ZERO);

        assertThat(status(id)).isEqualTo("UNKNOWN");
        assertThat(dispatcher.dispatch(id)).isFalse();
        assertThat(channel.performed).hasSize(1);
    }

    @Test
    void recoveryLeavesARecentDispatchAlone() {
        long id = store.addApproved("fake", PAYLOAD);
        channel.mode = Mode.CRASH_AFTER_SENDING;
        assertThatThrownBy(() -> dispatcher.dispatch(id)).isInstanceOf(SimulatedCrash.class);

        // Within the stale threshold, the dispatcher might still be waiting on the provider.
        dispatcher.recover(Duration.ofMinutes(5));

        assertThat(status(id)).isEqualTo("DISPATCHING");
    }

    @Test
    void emailToAnyoneOtherThanAnAdultIsRefusedBeforeTheProviderIsCalled() {
        var guarded = new RecipientGuard("parent.a@example.com,parent.b@example.com");
        var gmail = new FakeChannel() {
            @Override
            public String name() {
                return "gmail";
            }
        };
        Dispatcher guardedDispatcher = new Dispatcher(store, List.of(gmail), guarded);
        long id = store.addApproved("gmail", """
                {"to":["stranger@example.org"],"subject":"Hi","body":"Test"}""");

        guardedDispatcher.dispatch(id);

        assertThat(status(id)).isEqualTo("FAILED");
        assertThat(gmail.performed).isEmpty();
    }

    @Test
    void rejectedActionFailsAndIsNotRetried() {
        long id = store.addApproved("fake", PAYLOAD);
        channel.mode = Mode.REJECTING;

        dispatcher.dispatch(id);

        assertThat(status(id)).isEqualTo("FAILED");
        assertThat(dispatcher.dispatch(id)).isFalse();
        assertThat(channel.performed).isEmpty();
    }

    private String status(long id) {
        return jdbc.sql("select status from outbox_action where id = :id")
                .param("id", id)
                .query(String.class)
                .single();
    }

    enum Mode { WORKING, CRASH_BEFORE_SENDING, CRASH_AFTER_SENDING, TIME_OUT_AFTER_SENDING, REJECTING }

    /**
     * An Error, not an Exception, so the dispatcher doesn't catch it: the action is
     * left exactly as a killed process would leave it, in DISPATCHING.
     */
    static class SimulatedCrash extends Error {
    }

    /** Stands in for a provider. {@code performed} is its record of side effects, like a Sent folder. */
    static class FakeChannel implements Channel {

        final List<String> performed = new CopyOnWriteArrayList<>();
        volatile Mode mode = Mode.WORKING;
        volatile boolean canLookUp = true;

        @Override
        public String name() {
            return "fake";
        }

        @Override
        public SendResult send(String idempotencyKey, String payload) {
            if (mode == Mode.CRASH_BEFORE_SENDING) {
                throw new SimulatedCrash();
            }
            if (mode == Mode.REJECTING) {
                return new SendResult.Rejected("recipient not allowed");
            }
            performed.add(idempotencyKey);
            if (mode == Mode.CRASH_AFTER_SENDING) {
                throw new SimulatedCrash();
            }
            if (mode == Mode.TIME_OUT_AFTER_SENDING) {
                throw new IllegalStateException("read timed out");
            }
            return new SendResult.Sent("msg-" + idempotencyKey);
        }

        @Override
        public Lookup lookup(String idempotencyKey) {
            if (!canLookUp) {
                return new Lookup.CannotTell();
            }
            return performed.contains(idempotencyKey)
                    ? new Lookup.Found("msg-" + idempotencyKey)
                    : new Lookup.NotFound();
        }
    }
}
