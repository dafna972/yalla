package yalla.approval;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Approval-rate and time-to-approve metrics, as one query over the outbox (ADR 0026). They answer
 * whether a change to what needs approval changed how often adults approve, and how long they take.
 *
 * <p>Requests are counted by when the current version was asked for. An edit or a re-approval after an
 * emergency stop asks again, so it starts a new time to approve.
 */
@Repository
public class ApprovalMetrics {

    /**
     * @param requests            approval requests asked for in the window
     * @param approved            requests with an approval on record (approved_at set)
     * @param rejected            requests an adult rejected
     * @param expired             requests that passed their expiry with no decision
     * @param pending             requests still awaiting a decision
     * @param edited              requests whose payload an adult changed (request_no above zero)
     * @param approvalRate        approved / (approved + rejected + expired); empty when none has ended
     * @param medianSeconds       median seconds from request to approval, for approved requests
     * @param p90Seconds         90th percentile seconds from request to approval
     */
    public record Summary(long requests, long approved, long rejected, long expired, long pending, long edited,
                          Optional<Double> approvalRate, Optional<Double> medianSeconds, Optional<Double> p90Seconds) {
    }

    /**
     * One provenance's requests and outcomes (ADR 0032). {@code provenance} is {@code NONE} for rows that
     * have no recorded source, such as rows from before V8.
     */
    public record ByProvenance(String provenance, long requests, long approved, long rejected, long expired) {
    }

    private final JdbcClient jdbc;

    public ApprovalMetrics(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * The same counts split by where the request came from (ADR 0032). This is what shows whether a change to
     * the rules (ADR 0020) changed how often adults are asked, for each source separately.
     */
    public List<ByProvenance> byProvenance(Instant since, Instant until) {
        return jdbc.sql("""
                        select coalesce(provenance, 'NONE')                          as provenance,
                               count(*)                                              as requests,
                               count(*) filter (where approved_at is not null)       as approved,
                               count(*) filter (where status = 'REJECTED')           as rejected,
                               count(*) filter (where status = 'EXPIRED')            as expired
                          from outbox_action
                         where approval_expires_at is not null
                           and requested_at >= :since and requested_at < :until
                         group by 1
                         order by 1
                        """)
                .param("since", Timestamp.from(since))
                .param("until", Timestamp.from(until))
                .query((rs, row) -> new ByProvenance(rs.getString("provenance"), rs.getLong("requests"),
                        rs.getLong("approved"), rs.getLong("rejected"), rs.getLong("expired")))
                .list();
    }

    /** Requests asked for in {@code [since, until)}. Rows from before V6 have no request time and are not counted. */
    public Summary summary(Instant since, Instant until) {
        Summary raw = jdbc.sql("""
                        select count(*)                                              as requests,
                               count(*) filter (where approved_at is not null)       as approved,
                               count(*) filter (where status = 'REJECTED')           as rejected,
                               count(*) filter (where status = 'EXPIRED')            as expired,
                               count(*) filter (where status = 'AWAITING_APPROVAL')  as pending,
                               count(*) filter (where request_no > 0)                as edited,
                               percentile_cont(0.5) within group (order by
                                   extract(epoch from approved_at - requested_at)::double precision)
                                   filter (where approved_at is not null)            as median_seconds,
                               percentile_cont(0.9) within group (order by
                                   extract(epoch from approved_at - requested_at)::double precision)
                                   filter (where approved_at is not null)            as p90_seconds
                          from outbox_action
                         where approval_expires_at is not null
                           and requested_at >= :since and requested_at < :until
                        """)
                .param("since", Timestamp.from(since))
                .param("until", Timestamp.from(until))
                .query((rs, row) -> new Summary(rs.getLong("requests"), rs.getLong("approved"),
                        rs.getLong("rejected"), rs.getLong("expired"), rs.getLong("pending"), rs.getLong("edited"),
                        Optional.empty(), Optional.ofNullable(rs.getObject("median_seconds", Double.class)),
                        Optional.ofNullable(rs.getObject("p90_seconds", Double.class))))
                .single();
        long ended = raw.approved() + raw.rejected() + raw.expired();
        Optional<Double> rate = ended == 0 ? Optional.empty() : Optional.of((double) raw.approved() / ended);
        return new Summary(raw.requests(), raw.approved(), raw.rejected(), raw.expired(), raw.pending(), raw.edited(),
                rate, raw.medianSeconds(), raw.p90Seconds());
    }
}
