package yalla.queue;

import java.time.Duration;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** A job queue stored in Postgres, safe for several workers claiming at once. */
@Repository
public class JobQueue {

    private final JdbcClient jdbc;

    public JobQueue(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public long enqueue(String type, String payloadJson) {
        return jdbc.sql("""
                        insert into job (type, payload)
                        values (:type, cast(:payload as jsonb))
                        returning id
                        """)
                .param("type", type)
                .param("payload", payloadJson)
                .query(Long.class)
                .single();
    }

    /**
     * Claims the oldest ready job, or a running job whose lease has expired because
     * its worker crashed. SKIP LOCKED lets concurrent workers each take a different
     * job instead of waiting on the same row.
     */
    public Optional<Job> claimNext(Duration lease) {
        return jdbc.sql("""
                        update job
                           set status = 'RUNNING',
                               attempts = attempts + 1,
                               locked_until = now() + make_interval(secs => :leaseSeconds)
                         where id = (
                               select id from job
                                where (status = 'QUEUED' and run_at <= now())
                                   or (status = 'RUNNING' and locked_until <= now())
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
}
