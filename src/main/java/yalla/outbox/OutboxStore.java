package yalla.outbox;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * The outbox state machine in Postgres. Each transition is one conditional update
 * (a compare-and-set on status and attempt), so two dispatchers, or a dispatcher
 * and recovery, can't both apply a transition to the same action.
 */
@Repository
public class OutboxStore {

    private final JdbcClient jdbc;

    public OutboxStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public long addApproved(String channel, String payloadJson) {
        return jdbc.sql("""
                        insert into outbox_action (channel, payload)
                        values (:channel, cast(:payload as jsonb))
                        returning id
                        """)
                .param("channel", channel)
                .param("payload", payloadJson)
                .query(Long.class)
                .single();
    }

    /**
     * APPROVED to DISPATCHING. Commits on its own, before the external call, so a
     * crash during the call leaves the action visibly in flight.
     */
    public Optional<OutboxAction> startDispatch(long id) {
        return jdbc.sql("""
                        update outbox_action
                           set status = 'DISPATCHING',
                               dispatch_attempts = dispatch_attempts + 1,
                               dispatching_since = now()
                         where id = :id and status = 'APPROVED'
                        returning id, channel, payload::text as payload, dispatch_attempts
                        """)
                .param("id", id)
                .query(OutboxStore::toAction)
                .optional();
    }

    /**
     * DISPATCHING or UNKNOWN to SENT. UNKNOWN is accepted because the provider's
     * answer is the truth, whether it comes from a slow dispatcher or from a lookup.
     */
    public boolean recordSent(OutboxAction action, String providerRef) {
        return jdbc.sql("""
                        update outbox_action
                           set status = 'SENT', provider_ref = :ref, dispatching_since = null
                         where id = :id and dispatch_attempts = :attempt
                           and status in ('DISPATCHING', 'UNKNOWN')
                        """)
                .param("ref", providerRef)
                .param("id", action.id())
                .param("attempt", action.attempt())
                .update() == 1;
    }

    /** DISPATCHING to FAILED, when the provider refused. Final. */
    public boolean recordFailed(OutboxAction action, String reason) {
        return moveFromDispatching(action, "FAILED", reason);
    }

    /** DISPATCHING to UNKNOWN, when the call ended without a definite answer. */
    public boolean recordUnknown(OutboxAction action, String reason) {
        return moveFromDispatching(action, "UNKNOWN", reason);
    }

    private boolean moveFromDispatching(OutboxAction action, String status, String reason) {
        return jdbc.sql("""
                        update outbox_action
                           set status = :status, failure_reason = :reason, dispatching_since = null
                         where id = :id and dispatch_attempts = :attempt and status = 'DISPATCHING'
                        """)
                .param("status", status)
                .param("reason", reason)
                .param("id", action.id())
                .param("attempt", action.attempt())
                .update() == 1;
    }

    /**
     * DISPATCHING to UNKNOWN for actions in flight longer than {@code staleAfter}:
     * their dispatcher crashed. {@code staleAfter} must be longer than any channel's
     * call timeout, so a dispatcher that is only slow is never declared crashed.
     */
    public int markStaleDispatchesUnknown(Duration staleAfter) {
        return jdbc.sql("""
                        update outbox_action
                           set status = 'UNKNOWN', failure_reason = 'dispatcher stopped mid-call'
                         where status = 'DISPATCHING'
                           and dispatching_since <= now() - make_interval(secs => :staleSeconds)
                        """)
                .param("staleSeconds", staleAfter.toMillis() / 1000.0)
                .update();
    }

    public List<OutboxAction> findUnknown() {
        return jdbc.sql("""
                        select id, channel, payload::text as payload, dispatch_attempts
                          from outbox_action
                         where status = 'UNKNOWN'
                         order by id
                        """)
                .query(OutboxStore::toAction)
                .list();
    }

    /** UNKNOWN to APPROVED, once the provider confirmed the side effect never happened. */
    public boolean releaseForRetry(OutboxAction action) {
        return jdbc.sql("""
                        update outbox_action
                           set status = 'APPROVED', dispatching_since = null
                         where id = :id and dispatch_attempts = :attempt and status = 'UNKNOWN'
                        """)
                .param("id", action.id())
                .param("attempt", action.attempt())
                .update() == 1;
    }

    private static OutboxAction toAction(ResultSet rs, int rowNum) throws SQLException {
        return new OutboxAction(
                rs.getLong("id"), rs.getString("channel"), rs.getString("payload"), rs.getInt("dispatch_attempts"));
    }
}
