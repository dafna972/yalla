package yalla.planner;

import java.sql.Timestamp;
import java.time.Instant;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import yalla.policy.ActionType;

/** Writes and counts the candidate actions that did not become a proposed action (ADR 0028). Insert-only. */
@Repository
public class PlannerDrops {

    private final JdbcClient jdbc;

    public PlannerDrops(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public void record(String messageId, ActionType type, String reason, Instant now) {
        jdbc.sql("""
                        insert into planner_drop (created_at, message_id, action_type, reason)
                        values (:now, :messageId, :type, :reason)
                        """)
                .param("now", Timestamp.from(now))
                .param("messageId", messageId)
                .param("type", type.name())
                .param("reason", reason)
                .update();
    }

    /** Drops recorded in {@code [since, until)}. */
    public long count(Instant since, Instant until) {
        return jdbc.sql("""
                        select count(*) from planner_drop
                         where created_at >= :since and created_at < :until
                        """)
                .param("since", Timestamp.from(since))
                .param("until", Timestamp.from(until))
                .query(Long.class)
                .single();
    }
}
