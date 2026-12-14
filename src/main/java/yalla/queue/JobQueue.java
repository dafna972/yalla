package yalla.queue;

import java.time.Duration;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** A job queue stored in Postgres, safe for several workers claiming at once. */
@Repository
public class JobQueue {

    public static final int DEFAULT_MAX_ATTEMPTS = 5;

    private final JdbcClient jdbc;
    private final Backoff backoff;

    public JobQueue(JdbcClient jdbc, Backoff backoff) {
        this.jdbc = jdbc;
        this.backoff = backoff;
    }

    public long enqueue(String type, String payloadJson) {
        return enqueue(type, payloadJson, DEFAULT_MAX_ATTEMPTS);
    }

    /** {@code maxAttempts} counts every claim, including ones whose worker crashed. */
    public long enqueue(String type, String payloadJson, int maxAttempts) {
        return jdbc.sql("""
                        insert into job (type, payload, max_attempts)
                        values (:type, cast(:payload as jsonb), :maxAttempts)
                        returning id
                        """)
                .param("type", type)
                .param("payload", payloadJson)
                .param("maxAttempts", maxAttempts)
                .query(Long.class)
                .single();
    }

    /**
     * Claims the oldest ready job, or a running job whose lease has expired because
     * its worker crashed. SKIP LOCKED lets concurrent workers each take a different
     * job instead of waiting on the same row.
     */
    public Optional<Job> claimNext(Duration lease) {
        buryJobsWhoseLastAttemptCrashed();
        return jdbc.sql("""
                        update job
                           set status = 'RUNNING',
                               attempts = attempts + 1,
                               locked_until = now() + make_interval(secs => :leaseSeconds)
                         where id = (
                               select id from job
                                where (status = 'QUEUED' and run_at <= now())
                                   or (status = 'RUNNING' and locked_until <= now()
                                       and attempts < max_attempts)
                                order by run_at
                                limit 1
                                for update skip locked)
                        returning id, type, payload::text as payload, attempts
                        """)
                .param("leaseSeconds", lease.toMillis() / 1000.0)
                .query((rs, rowNum) -> new Job(
                        rs.getLong("id"), rs.getString("type"), rs.getString("payload"), rs.getInt("attempts")))
                .optional();
    }

    /**
     * A worker that crashes never calls {@link #fail}, so attempts used up by crashes
     * are caught here. Without this, a job that crashes its worker every time (a
     * "poison pill") would be claimed again forever.
     */
    private void buryJobsWhoseLastAttemptCrashed() {
        jdbc.sql("""
                        update job
                           set status = 'DEAD', locked_until = null,
                               last_error = 'lease expired on the last attempt'
                         where status = 'RUNNING' and locked_until <= now()
                           and attempts >= max_attempts
                        """)
                .update();
    }

    /** Marks the job done, unless its lease expired and another worker re-claimed it. */
    public boolean complete(Job job) {
        int updated = jdbc.sql("""
                        update job
                           set status = 'DONE', locked_until = null
                         where id = :id and status = 'RUNNING' and attempts = :attempt
                        """)
                .param("id", job.id())
                .param("attempt", job.attempt())
                .update();
        return updated == 1;
    }

    /**
     * Records a failed attempt. The job is queued again after a backoff, or becomes
     * DEAD if this was its last attempt. Like {@link #complete}, it does nothing if
     * another worker has re-claimed the job.
     */
    public boolean fail(Job job, String error) {
        int updated = jdbc.sql("""
                        update job
                           set status = case when attempts < max_attempts then 'QUEUED' else 'DEAD' end,
                               run_at = case when attempts < max_attempts
                                             then now() + make_interval(secs => :delaySeconds)
                                             else run_at end,
                               locked_until = null,
                               last_error = :error
                         where id = :id and status = 'RUNNING' and attempts = :attempt
                        """)
                .param("delaySeconds", backoff.delayAfter(job.attempt()).toMillis() / 1000.0)
                .param("error", error)
                .param("id", job.id())
                .param("attempt", job.attempt())
                .update();
        return updated == 1;
    }
}
