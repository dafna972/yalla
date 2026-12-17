# 0033. A message's model calls, drops and actions are joined by its channel message ID

Status: Accepted (Milestone 8 work)

## Context

Review point 7 asked that a decision can be traced to the model calls that produced it (ADR 0021). Each `llm_call` row carries the channel's message ID, and each `planner_drop` row does too. Outbox actions did not, so an action could not be linked to the message that made it.

## Decision

1. **Migration V9 adds `message_id` to `outbox_action`.** It is indexed, and nullable. Rows from before V9 do not know their message, and Yalla's own status replies have none (ADR 0031).
2. **The router stores the message ID on every action it submits.** `CandidateRouter` passes the message's external ID to the approval service, which writes it on the approval request or the autonomous action.
3. **The join is a query, not a copy.** `DecisionLineage.forMessage` reads the message's `llm_call` rows, its `outbox_action` rows and its `planner_drop` rows, and returns them together. Nothing is duplicated, so the three tables stay the source of truth.
4. **The lineage holds no content.** It has attempt numbers, outcomes, prompt versions, action IDs, statuses, provenance and drop reasons. It does not have the message, the prompt or the model's output (ADR 0021).

## Consequences

- An adult can be shown, for one message, what was asked of the model, what Yalla proposed, what was dropped and why. This is the basis for explaining a decision.
- The join depends on the channel message ID being stable. Gmail IDs are stable, so this holds for the simulator and for Stage 2.
- The link is only as good as the ID written. Any new path that creates an outbox action must pass the message ID, or the action is invisible to the join.
- Rejected alternative: a decision table that copies each decision. It would be a second source of truth, and it would need its own migration for each new kind of decision.

Related: [ADR 0021](0021-llm-call-lineage.md), [ADR 0028](0028-candidate-router-counts-every-drop.md), [ADR 0031](0031-rejection-notice-to-the-adults.md).
