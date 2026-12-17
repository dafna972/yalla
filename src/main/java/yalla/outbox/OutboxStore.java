package yalla.outbox;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import yalla.policy.Provenance;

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
        return addApproved(channel, payloadJson, Instant.now());
    }

    /** Adds an action that needs no approval (autonomous). {@code now} is when it was approved. */
    public long addApproved(String channel, String payloadJson, Instant now) {
        return addApproved(channel, payloadJson, now, null);
    }

    /**
     * As above, with where the action came from (ADR 0032). A null provenance is Yalla's own status reply
     * (ADR 0031), which has no adult or external source.
     */
    public long addApproved(String channel, String payloadJson, Instant now, Provenance provenance) {
        return addApproved(channel, payloadJson, now, provenance, null);
    }

    /** As above, with the channel message the action came from (ADR 0033). Null for Yalla's own replies. */
    public long addApproved(String channel, String payloadJson, Instant now, Provenance provenance,
                            String messageId) {
        return jdbc.sql("""
                        insert into outbox_action (channel, payload, approved_at, provenance, message_id)
                        values (:channel, cast(:payload as jsonb), :now, :provenance, :messageId)
                        returning id
                        """)
                .param("channel", channel)
                .param("payload", payloadJson)
                .param("now", Timestamp.from(now))
                .param("provenance", provenance == null ? null : provenance.name())
                .param("messageId", messageId)
                .query(Long.class)
                .single();
    }

    /** The emergency stop. While paused, nothing is dispatched (spec §7). */
    public boolean isPaused() {
        return jdbc.sql("select paused from family_control where id = 1")
                .query(Boolean.class)
                .single();
    }

    public void setPaused(boolean paused, String changedBy, Instant now) {
        jdbc.sql("""
                        update family_control
                           set paused = :paused, changed_by = :by, changed_at = :now
                         where id = 1
                        """)
                .param("paused", paused)
                .param("by", changedBy)
                .param("now", Timestamp.from(now))
                .update();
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
        return recordSent(action, providerRef, null);
    }

    /**
     * Marks the send done. If the action is an approval request's email (ADR 0034) and the provider
     * reported a thread, the request's thread is bound to it in the same statement, so an adult's reply
     * in that thread is the only reply that can decide the request.
     */
    public boolean recordSent(OutboxAction action, String providerRef, String threadRef) {
        return jdbc.sql("""
                        with sent as (
                            update outbox_action
                               set status = 'SENT', provider_ref = :ref, dispatching_since = null
                             where id = :id and dispatch_attempts = :attempt
                               and status in ('DISPATCHING', 'UNKNOWN')
                            returning request_for
                        ), bound as (
                            update outbox_action
                               set thread_id = cast(:thread as text)
                             where cast(:thread as text) is not null
                               and status = 'AWAITING_APPROVAL'
                               and id in (select request_for from sent where request_for is not null)
                            returning id
                        )
                        select count(*) from sent
                        """)
                .param("ref", providerRef)
                .param("thread", threadRef)
                .param("id", action.id())
                .param("attempt", action.attempt())
                .query(Long.class)
                .single() == 1;
    }

    /** An email that asks the adults to decide an approval request (ADR 0034). It is sent before the request is bound. */
    public long addRequestEmail(String channel, String payloadJson, Instant now, long requestFor) {
        return jdbc.sql("""
                        insert into outbox_action (channel, payload, approved_at, request_for)
                        values (:channel, cast(:payload as jsonb), :now, :requestFor)
                        returning id
                        """)
                .param("channel", channel)
                .param("payload", payloadJson)
                .param("now", Timestamp.from(now))
                .param("requestFor", requestFor)
                .query(Long.class)
                .single();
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
