# 0027. The outbox refuses any email that is not addressed only to the adults

Status: Accepted (Milestone 8 work)

## Context

The planner maps an adult's `SEND_EMAIL` to `INTERNAL` without reading an address (ADR 0018). That is safe only if nothing can mail a stranger after the planner has decided. Once sends are wired, a bug in the planner table, in the pipeline, or in a payload builder would reach the outbox with no further check.

The outbox is the last step before the provider, and every email passes through it (ADR 0004), so a check there covers every path, including a retry or a recovery.

## Decision

`RecipientGuard` runs in `Dispatcher.dispatch`, after the action is claimed and before any provider call. For the `gmail` channel, every address in the payload's `to` array must be one of `yalla.adults`. Otherwise the action is recorded as `FAILED` with the reason, and the provider is never called.

1. **Fails closed.** With no adults configured, every guarded send is refused. A `to` that is not a non-empty array of addresses is refused, because the Gmail channel would otherwise send to nobody.
2. **Only the outbox knows the rule.** The guard reads the payload and the channel name. It does not read the planner's output, so the planner can be wrong and the guard still holds.
3. **Refusal is final.** `FAILED` is not retried. A refused send is a bug to fix, not a transient error.
4. **Scope.** Only `gmail` is guarded here. Calendar payloads have no email recipients. Any future channel that sends to people must be added to `GUARDED_CHANNELS`, and a test must cover it.

## Consequences

- An adult's `SEND_EMAIL` can be autonomous (ADR 0018) only because this guard exists. If the guard is removed, decision 1 in `open-items.md` must be revisited.
- A stranger's address cannot reach the provider through the outbox, whatever the planner or model returns.
- Addresses come from the `yalla.adults` setting, which is set through the environment and never committed (`application.yml`).
- Rejected alternative: check in the planner. The planner reads no address, so it cannot check one.
- Rejected alternative: check only at approval time. A retry or a recovery would skip that check.
- Not covered: cc and bcc. The Gmail channel sends only to `to`, so they never leave. If it ever sends them, the guard must check them too.

Related: [ADR 0004](0004-outbox-for-side-effects.md), [ADR 0018](0018-deterministic-planner.md).
