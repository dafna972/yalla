# 0028. Candidate actions go through the router, and every one that does not run is counted

Status: Accepted (Milestone 8 work)

## Context

The planner (ADR 0018) turns a candidate action into a `ProposedAction`, and the approval service (ADR 0011) asks the permission engine what to do with it. Nothing connected the two to the extraction output. A candidate could be dropped without a trace, and an action with no channel to carry it had nowhere to go.

## Decision

1. **`CandidateRouter` is the only path from extraction to approval.** For each candidate action it calls `Planner.plan` with the candidate's type and the extraction's provenance, and nothing else. The message text is not passed in.
2. **Every candidate ends in one of two places.** It is either submitted to the approval service, or counted as a drop in `planner_drop` with a reason. Nothing is discarded silently. A drop is logged and stored with the message's channel ID, the action type and the reason, never the message text.
3. **A planned action with no channel is a drop.** The planner decides what an action may do. A `ChannelMap` decides how it is carried out, and it names the outbox channel and the payload. If no channel is wired for a type, the action is dropped with the reason "no channel is wired for this action type yet". This keeps an action from entering the outbox with a channel that does not exist.
4. **The default channel map wires nothing.** `NoChannelsWired` answers empty for every type, so in production every planned action is a counted drop until a payload builder is written for its type. Each new mapping is a code change and a test.
5. **Rejections and drops are counted separately.** Parser rejections are counted in `llm_call` (ADR 0026). Planner drops are counted in `planner_drop`. A message can appear in both.

## Consequences

- An action cannot reach the outbox by way of the router without a channel mapping and the planner's approval, so the router adds no new route to a send. Sends still pass the outbox guard (ADR 0027).
- Nothing reaches a channel in production yet. Every candidate is counted, and the counts show how often the planner or the missing mappings drop work.
- Payloads are not built here. A candidate action carries only a type, a description and a source, so a payload builder needs structured fields that the extraction does not yet produce. That is a separate decision, recorded in `docs/open-items.md`.
- Rejected alternative: drop unwired actions silently until the mapping exists. Then the counts would not show the work the system cannot yet do.
- Rejected alternative: let the planner name the channel. The planner is a fixed table with no payload knowledge, and a channel is a delivery concern, so the two stay separate.

Related: [ADR 0017](0017-one-retry-with-parser-errors.md), [ADR 0018](0018-deterministic-planner.md), [ADR 0027](0027-outbox-guard-recipients-are-the-adults.md).
