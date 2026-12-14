package yalla.queue;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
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

/** Runs the queue against a real Postgres, because SKIP LOCKED and leases can't be mocked meaningfully. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@Testcontainers
class JobQueueTest {

    private static final Duration LEASE = Duration.ofMinutes(5);

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    @Autowired
    JobQueue queue;

    @Autowired
    JdbcClient jdbc;

    @BeforeEach
    void emptyQueue() {
        jdbc.sql("truncate job").update();
    }

    @Test
    void claimsAnEnqueuedJobOnlyOnce() {
        long id = queue.enqueue("send-reminder", "{\"to\":\"050-000-0000\"}");

        Job job = queue.claimNext(LEASE).orElseThrow();

        assertThat(job.id()).isEqualTo(id);
        assertThat(job.attempt()).isEqualTo(1);
        assertThat(queue.claimNext(LEASE)).isEmpty();
    }

    @Test
    void concurrentWorkersNeverClaimTheSameJob() {
        int jobs = 50;
        for (int i = 0; i < jobs; i++) {
            queue.enqueue("send-reminder", "{}");
        }

        List<Long> claimed = Collections.synchronizedList(new ArrayList<>());
        try (ExecutorService workers = Executors.newFixedThreadPool(8)) {
            for (int w = 0; w < 8; w++) {
                workers.submit(() -> {
                    Optional<Job> job;
                    while ((job = queue.claimNext(LEASE)).isPresent()) {
                        claimed.add(job.get().id());
                    }
                });
            }
        }

        assertThat(claimed).hasSize(jobs).doesNotHaveDuplicates();
    }

    @Test
    void jobOfACrashedWorkerIsClaimedAgainAfterItsLeaseExpires() {
        long id = queue.enqueue("send-reminder", "{}");
        queue.claimNext(Duration.ZERO).orElseThrow(); // this worker "crashes" and never completes

        Job retried = queue.claimNext(LEASE).orElseThrow();

        assertThat(retried.id()).isEqualTo(id);
        assertThat(retried.attempt()).isEqualTo(2);
    }

    @Test
    void workerWhoseLeaseExpiredCannotCompleteTheJob() {
        queue.enqueue("send-reminder", "{}");
        Job stale = queue.claimNext(Duration.ZERO).orElseThrow();
        Job current = queue.claimNext(LEASE).orElseThrow();

        assertThat(queue.complete(stale)).isFalse();
        assertThat(queue.complete(current)).isTrue();
        assertThat(queue.claimNext(LEASE)).isEmpty();
    }

    @Test
    void failedJobIsRetriedOnlyAfterItsBackoff() {
        JobQueue queue = withBackoff(Duration.ofMinutes(1));
        long id = queue.enqueue("send-reminder", "{}", 3);
        Job first = queue.claimNext(LEASE).orElseThrow();

        assertThat(queue.fail(first, "provider unavailable")).isTrue();
        assertThat(status(id)).isEqualTo("QUEUED");
        assertThat(queue.claimNext(LEASE)).isEmpty(); // still backing off

        fastForwardPastBackoff(id);
        Job retry = queue.claimNext(LEASE).orElseThrow();
        assertThat(retry.attempt()).isEqualTo(2);
    }

    @Test
    void jobIsDeadAfterItsLastFailedAttempt() {
        JobQueue queue = withBackoff(Duration.ZERO);
        long id = queue.enqueue("send-reminder", "{}", 2);

        queue.fail(queue.claimNext(LEASE).orElseThrow(), "provider unavailable");
        queue.fail(queue.claimNext(LEASE).orElseThrow(), "provider unavailable again");

        assertThat(status(id)).isEqualTo("DEAD");
        assertThat(lastError(id)).isEqualTo("provider unavailable again");
        assertThat(queue.claimNext(LEASE)).isEmpty();
    }

    @Test
    void jobThatCrashesItsWorkerOnTheLastAttemptIsDead() {
        long id = queue.enqueue("send-reminder", "{}", 1);
        queue.claimNext(Duration.ZERO).orElseThrow(); // the worker "crashes" on attempt 1 of 1

        assertThat(queue.claimNext(LEASE)).isEmpty();
        assertThat(status(id)).isEqualTo("DEAD");
        assertThat(lastError(id)).isEqualTo("lease expired on the last attempt");
    }

    @Test
    void workerWhoseLeaseExpiredCannotFailTheJob() {
        long id = queue.enqueue("send-reminder", "{}");
        Job stale = queue.claimNext(Duration.ZERO).orElseThrow();
        queue.claimNext(LEASE).orElseThrow();

        assertThat(queue.fail(stale, "too late")).isFalse();
        assertThat(status(id)).isEqualTo("RUNNING");
    }

    private JobQueue withBackoff(Duration delay) {
        return new JobQueue(jdbc, new Backoff(delay, delay, () -> 1.0));
    }

    /** Moves run_at to now, as if the backoff had passed, so the test doesn't have to wait. */
    private void fastForwardPastBackoff(long id) {
        jdbc.sql("update job set run_at = now() where id = :id").param("id", id).update();
    }

    private String status(long id) {
        return jdbc.sql("select status from job where id = :id").param("id", id).query(String.class).single();
    }

    private String lastError(long id) {
        return jdbc.sql("select last_error from job where id = :id").param("id", id).query(String.class).single();
    }
}
