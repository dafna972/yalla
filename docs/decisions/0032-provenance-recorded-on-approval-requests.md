# 0032. Every outbox action records its provenance, and the approval metrics split by it

Status: Accepted (Milestone 8 work)

## Context

ADR 0020 decides when a request counts as the adult's own words and when it is external content, and that decides whether an action needs approval (ADR 0018). The approval metrics (ADR 0026) count requests and outcomes, but a request did not record its source. So the metrics could not say whether a change to ADR 0020 reduced the number of approvals, even with live data.

## Decision

1. **Migration V8 adds `provenance` to `outbox_action`.** The values are `ADULT_INSTRUCTION` and `EXTERNAL_CONTENT`, the same as the `Provenance` enum. The column is nullable: rows from before V8 do not know their source, and Yalla's own status replies have none (ADR 0031).
2. **Both insert paths record it.** An approval request and an autonomous action are written with the provenance of the `ProposedAction` they came from. The planner copies provenance and never upgrades it (ADR 0018), so the stored value is the one the permission engine used.
3. **The metrics split by provenance.** `ApprovalMetrics.byProvenance` returns requests, approvals, rejections and expiries for each source in a window. Rows with no source are grouped as `NONE`, so they are not mixed into either source.
4. **Nothing is changed in the rules.** This only records and reports. ADR 0020 and the permission engine behave as before.

## Consequences

- A change to how external content is handled can be measured: the split shows how many requests from each source were asked and how many were approved.
- The split needs live approval volume to mean anything. Until then, the numbers are exact but small.
- Rows that are `NONE` are not evidence for either side. The metrics report them separately so they do not skew a comparison.
- Rejected alternative: infer provenance later from the payload. The payload has no source field, so it would be a guess.

Related: [ADR 0018](0018-deterministic-planner.md), [ADR 0020](0020-own-words-from-the-message-shape.md), [ADR 0026](0026-measurement-is-a-query.md), [ADR 0031](0031-rejection-notice-to-the-adults.md).
