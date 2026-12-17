# 0031. A rejected message gets a fixed notice to the two adults, in its own thread

Status: Accepted (Milestone 8 work). The notice is built and tested through the outbox and the guard. Nothing calls it yet, because no inbound pipeline runs the reader on live mail.

## Context

When the reader rejects a message after its retry (ADR 0017), nothing is sent back. The adults have no way to know the message was lost, and a rejected school notice is the worst failure for this product (ADR 0017). Review point 3 asked for a threaded reply saying the message could not be read. The notification budget (spec §10) does not count replies in the thread.

## Decision

1. **`RejectionNotice` sends one fixed message to both adults.** It goes to every address in `yalla.adults`, in the rejected message's thread. The subject and body are constants.
2. **The subject of the rejected message is not echoed.** It came from outside the family, and a notice that repeats it could carry text the adults never saw in a message they trust. The fixed text tells the adults what happened, and the message itself stays in the thread.
3. **It goes through the outbox as an approved action.** The outbox guard (ADR 0027) checks that every recipient is an adult, and refuses otherwise. So the notice cannot reach anyone outside the family, even if the adults setting is wrong or the code changes later.
4. **It does not go through the permission engine.** A status reply is Yalla telling the adults what it did, not an action it takes on the family's behalf. The engine decides actions. Sending a fixed, guarded reply to the adults is a different case, and it is recorded here so that it stays a decision and not an accident. If this changes, the notice becomes a planner type.
5. **It fails closed with no adults.** With no adults configured, `couldNotRead` throws before anything is queued.

## Consequences

- An adult sees a notice when a message could not be read. The message is not retried by hand, and nothing is written to the family's records.
- The notice is one message per rejected message, so a burst of rejections is a burst of notices. The rejection count (ADR 0017) is the place to watch for that.
- The caller is not built. The pipeline that reads live mail does not exist yet, so the notice is tested in isolation. The call goes in when that pipeline is wired (open-items).
- Rejected alternative: send the notice through the planner as a `SEND_EMAIL`. The planner would have to map it to a provenance it does not have, and the notice would then need approval for a message to the adults.

Related: [ADR 0017](0017-one-retry-with-parser-errors.md), [ADR 0027](0027-outbox-guard-recipients-are-the-adults.md), [ADR 0028](0028-candidate-router-counts-every-drop.md).
