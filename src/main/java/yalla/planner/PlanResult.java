package yalla.planner;

import yalla.policy.ActionType;
import yalla.policy.ProposedAction;

/** What the planner did with one candidate action (ADR 0018). A dropped action is counted as a rejection. */
public sealed interface PlanResult {

    /** The action with every attribute filled in from the table. */
    record Planned(ProposedAction action) implements PlanResult {
    }

    /** No table entry, so no action is proposed. {@code reason} says why, for the log and the rejection count. */
    record Dropped(ActionType type, String reason) implements PlanResult {
    }
}
