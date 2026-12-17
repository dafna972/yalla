package yalla.lineage;

import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Joins one channel message to what Yalla did with it (ADR 0033): its model calls, the candidate actions
 * the planner dropped, and the outbox actions it became. Each part is read from its own table, so the
 * join is a query and nothing is copied.
 */
@Repository
public class DecisionLineage {

    /** One model call for the message. Never the prompt or the output. */
    public record Call(int attempt, String outcome, String promptVersion) {
    }

    /** One outbox action for the message, with its status and provenance. */
    public record Action(long id, String status, String provenance) {
    }

    /** One candidate action the planner dropped, with the reason. */
    public record Drop(String actionType, String reason) {
    }

    public record Lineage(List<Call> calls, List<Action> actions, List<Drop> drops) {
    }

    private final JdbcClient jdbc;

    public DecisionLineage(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Lineage forMessage(String messageId) {
        List<Call> calls = jdbc.sql("""
                        select attempt, outcome, prompt_version from llm_call
                         where message_id = :id order by id
                        """)
                .param("id", messageId)
                .query((rs, row) -> new Call(rs.getInt("attempt"), rs.getString("outcome"),
                        rs.getString("prompt_version")))
                .list();
        List<Action> actions = jdbc.sql("""
                        select id, status, provenance from outbox_action
                         where message_id = :id order by id
                        """)
                .param("id", messageId)
                .query((rs, row) -> new Action(rs.getLong("id"), rs.getString("status"),
                        rs.getString("provenance")))
                .list();
        List<Drop> drops = jdbc.sql("""
                        select action_type, reason from planner_drop
                         where message_id = :id order by id
                        """)
                .param("id", messageId)
                .query((rs, row) -> new Drop(rs.getString("action_type"), rs.getString("reason")))
                .list();
        return new Lineage(calls, actions, drops);
    }
}
