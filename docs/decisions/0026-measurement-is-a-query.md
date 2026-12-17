# 0026. Rejection counts and approval metrics are queries over lineage and the outbox, and approval time uses the application clock

Status: Accepted (Milestone 8 work, decided 2026-12-17)

## Context

Two numbers decide whether a change worked, and neither needs new storage:

- **Rejections** (review point 3). Every rejected extraction is already in `llm_call` (ADR 0021), with its errors and outcome.
- **Approval rate and time to approve** (review point 6). ADR 0020 changed what needs approval, and the review warns that approval fatigue undermines the safety model. The outbox already records each request and its decision (ADR 0011).

Checking the outbox showed a problem. `created_at` is set by the database clock, while `approved_at` is set by the application clock passed into each transition. Subtracting them would mix two clocks, and it would also count from the first version of a request, not the one the adult answered.

## Decision

1. **Rejections are a query over `llm_call`** (`LlmCallStore.rejectionCounts`). It reports messages read, first calls rejected, messages recovered by the retry, and messages finally rejected. A message is finally rejected only when its retry is rejected too.
2. **Approval requests record `requested_at`** (migration V6). It is set on the application clock when a request is created, edited, or requeued after an emergency stop. Time to approve is `approved_at - requested_at`, on one clock.
3. **Approval metrics are a query** (`ApprovalMetrics.summary`) over requests asked for in a window. They report counts by outcome, the approval rate (approved divided by approved, rejected and expired, so pending requests are excluded), the number of edited requests, and the median and 90th percentile time to approve.
4. **Rows from before V6 are not counted,** because they have no request time. No production rows of this kind existed when V6 was written.

## Consequences

- **The metrics cannot yet say whether ADR 0020 reduced approvals.** Requests carry no provenance, so a before-and-after comparison has to use time windows, and the approval pipeline does not run outside tests. The answer needs the planner and the request email (milestone 8), and a provenance column on requests so the split is per request. That is the first thing to add when the pipeline is wired.
- **A window is by request time, on the application clock,** while `llm_call.created_at` uses the database clock. The two clocks differ only by skew between the database and the application, which is small on one host. This is accepted and noted.
- **An edit or a requeue restarts the clock.** So the time to approve measures the wait for the current version, and an edit is counted once in `edited`.
- **Rejected: a metrics table written on each event.** The data is already recorded, and a second copy would drift from it.
