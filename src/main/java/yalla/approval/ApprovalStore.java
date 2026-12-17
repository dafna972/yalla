package yalla.approval;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import yalla.policy.Provenance;

/**
 * The approval transitions in Postgres. Each one is a conditional update: it applies only
 * if the row is still in the state and the thread the adult answered in, so two adults
 * deciding at once, or an approval arriving after an expiry or an edit, can't take effect.
 *
 * <p>Times are passed in, never read from the database clock, so tests control them.
 */
@Repository
public class ApprovalStore {

    /** Spec §7: approvals expire after 24 hours by default. */
    public static final Duration APPROVAL_TTL = Duration.ofHours(24);
    /** Spec §7: an approved external send waits 5 minutes before dispatch. */
    public static final Duration CANCEL_WINDOW = Duration.ofMinutes(5);
    /** Spec §7: approved sends older than this are listed for re-approval after an emergency stop. */
    public static final Duration STALE_AFTER = Duration.ofHours(1);

    /** The most recent action for a thread, if any. */
    public record Found(long id, String status) {
    }

    private final JdbcClient jdbc;

    public ApprovalStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public long addAwaitingApproval(String channel, String payloadJson, boolean external,
                                    String threadId, Instant now) {
        return addAwaitingApproval(channel, payloadJson, external, threadId, now, null);
    }

    /** As above, recording where the request came from (ADR 0032). */
    public long addAwaitingApproval(String channel, String payloadJson, boolean external,
                                    String threadId, Instant now, Provenance provenance) {
        return addAwaitingApproval(channel, payloadJson, external, threadId, now, provenance, null);
    }

    /** As above, with the channel message the request came from (ADR 0033). */
    public long addAwaitingApproval(String channel, String payloadJson, boolean external,
                                    String threadId, Instant now, Provenance provenance, String messageId) {
        return jdbc.sql("""
                        insert into outbox_action
                            (channel, payload, status, external, payload_hash, thread_id, approval_expires_at,
                             requested_at, provenance, message_id)
                        values (:channel, cast(:payload as jsonb), 'AWAITING_APPROVAL', :external,
                                :hash, :thread, :expires, :requested, :provenance, :messageId)
                        returning id
                        """)
                .param("provenance", provenance == null ? null : provenance.name())
                .param("messageId", messageId)
                .param("channel", channel)
                .param("payload", payloadJson)
                .param("external", external)
                .param("hash", sha256(payloadJson))
                .param("thread", threadId)
                .param("expires", ts(now.plus(APPROVAL_TTL)))
                .param("requested", ts(now))
                .query(Long.class)
                .single();
    }

    /**
     * Replaces the payload of a request that is still awaiting approval. The new payload gets
     * a new hash and a new thread, so an approval of the old payload can't apply to it.
     */
    public boolean edit(long id, String payloadJson, String newThreadId, Instant now) {
        return jdbc.sql("""
                        update outbox_action
                           set payload = cast(:payload as jsonb),
                               payload_hash = :hash,
                               thread_id = :thread,
                               approval_expires_at = :expires,
                               requested_at = :requested,
                               request_no = request_no + 1
                         where id = :id and status = 'AWAITING_APPROVAL' and approval_expires_at > :now
                        """)
                .param("payload", payloadJson)
                .param("hash", sha256(payloadJson))
                .param("thread", newThreadId)
                .param("expires", ts(now.plus(APPROVAL_TTL)))
                .param("requested", ts(now))
                .param("id", id)
                .param("now", ts(now))
                .update() == 1;
    }

    public Optional<Found> findByThread(String threadId) {
        return jdbc.sql("""
                        select id, status from outbox_action
                         where thread_id = :thread
                         order by id desc
                         limit 1
                        """)
                .param("thread", threadId)
                .query((rs, row) -> new Found(rs.getLong("id"), rs.getString("status")))
                .optional();
    }

    /**
     * AWAITING_APPROVAL to APPROVED, or to CANCEL_WINDOW for an external send. Only in the
     * thread the request was sent in, and only before the request expires. The approved hash
     * is the payload hash at this moment.
     */
    public boolean approve(long id, String threadId, String adult, Instant now) {
        return jdbc.sql("""
                        update outbox_action
                           set status = case when external then 'CANCEL_WINDOW' else 'APPROVED' end,
                               cancel_window_until = case when external
                                                          then cast(:windowEnd as timestamptz) end,
                               approved_hash = payload_hash,
                               approved_at = cast(:now as timestamptz),
                               decided_by = :adult
                         where id = :id and thread_id = :thread
                           and status = 'AWAITING_APPROVAL' and approval_expires_at > :now
                        """)
                .param("windowEnd", ts(now.plus(CANCEL_WINDOW)))
                .param("now", ts(now))
                .param("adult", adult)
                .param("id", id)
                .param("thread", threadId)
                .update() == 1;
    }

    /** AWAITING_APPROVAL to REJECTED. Final. Same binding as {@link #approve}. */
    public boolean reject(long id, String threadId, String adult, Instant now) {
        return jdbc.sql("""
                        update outbox_action
                           set status = 'REJECTED', decided_by = :adult
                         where id = :id and thread_id = :thread
                           and status = 'AWAITING_APPROVAL' and approval_expires_at > :now
                        """)
                .param("adult", adult)
                .param("id", id)
                .param("thread", threadId)
                .param("now", ts(now))
                .update() == 1;
    }

    /** CANCEL_WINDOW to CANCELLED, only inside the window. */
    public boolean cancel(long id, String adult, Instant now) {
        return jdbc.sql("""
                        update outbox_action
                           set status = 'CANCELLED', decided_by = :adult
                         where id = :id and status = 'CANCEL_WINDOW' and cancel_window_until > :now
                        """)
                .param("adult", adult)
                .param("id", id)
                .param("now", ts(now))
                .update() == 1;
    }

    /** AWAITING_APPROVAL past its expiry to EXPIRED. Returns how many expired. */
    public int expire(Instant now) {
        return jdbc.sql("""
                        update outbox_action
                           set status = 'EXPIRED'
                         where status = 'AWAITING_APPROVAL' and approval_expires_at <= :now
                        """)
                .param("now", ts(now))
                .update();
    }

    /** CANCEL_WINDOW past its window to APPROVED, ready for dispatch. */
    public int releaseElapsedCancelWindows(Instant now) {
        return jdbc.sql("""
                        update outbox_action
                           set status = 'APPROVED'
                         where status = 'CANCEL_WINDOW' and cancel_window_until <= :now
                        """)
                .param("now", ts(now))
                .update();
    }

    /**
     * After an emergency stop, sends that an adult approved before {@code approvedBefore} go
     * back to AWAITING_APPROVAL with a fresh expiry, so the adult confirms them again. Only
     * sends with a request thread qualify, because that is where the adult can answer. Sends
     * that needed no approval (autonomous) and sends still in DISPATCHING are left alone.
     */
    public int requeueApprovedBefore(Instant approvedBefore, Instant now) {
        return jdbc.sql("""
                        update outbox_action
                           set status = 'AWAITING_APPROVAL',
                               approval_expires_at = :expires,
                               requested_at = :requested,
                               approved_hash = null,
                               approved_at = null,
                               cancel_window_until = null
                         where status in ('APPROVED', 'CANCEL_WINDOW')
                           and thread_id is not null
                           and approved_at <= :before
                        """)
                .param("expires", ts(now.plus(APPROVAL_TTL)))
                .param("requested", ts(now))
                .param("before", ts(approvedBefore))
                .update();
    }

    private static Timestamp ts(Instant instant) {
        return Timestamp.from(instant);
    }

    /** The hash of the payload text as requested. Stored so an approval can be tied to it. */
    static String sha256(String text) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is always available", e);
        }
    }
}
