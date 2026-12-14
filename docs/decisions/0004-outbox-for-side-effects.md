# 0004. Every external side effect goes through an outbox

Status: Accepted (Milestone 2)

## Context

Yalla sends email and writes calendar events. If the process crashes during a provider call, it can't know whether the call took effect. Resending risks a duplicate message, and not resending risks a lost one.

## Decision

Each side effect is an `outbox_action` row with its own state machine (see [architecture](../architecture.md#outbox-outbox)).

1. Mark the action `DISPATCHING` and commit.
2. Call the provider with the stable key `yalla-action-<id>`.
3. Record the result: `SENT`, `FAILED` (the provider refused) or `UNKNOWN` (timeout or exception).

Every transition is one conditional `update ... where status = ? and dispatch_attempts = ?`. The `Dispatcher` is not `@Transactional`. `recover()` marks stale `DISPATCHING` rows `UNKNOWN`, then asks the provider about each one through `Channel.lookup(key)`: found means `SENT`, not found means back to `APPROVED`, and "can't tell" stays `UNKNOWN` for an adult to decide. `SendResult` and `Lookup` are sealed interfaces, so every outcome must be handled.

## Consequences

- A crash leaves a trace instead of a silent gap. `UNKNOWN` actions are reconciled, never retried blindly.
- No database connection is held across a network call.
- The stale threshold must be longer than the provider call timeout, or recovery could release an action that is still in flight.
- Each channel must offer a lookup by key, or accept that its unknowns go to an adult.
