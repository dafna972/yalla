# 0011. Approvals are conditional state changes, bound to a thread and a payload hash

Status: Accepted (Milestone 6)

## Context

An action that needs an adult's approval waits in the outbox. Two adults may answer at the same time. An approval can arrive after the request has expired, after the payload was edited, or from a reply to a different request. The family can also stop everything at once. Spec §7 sets the rules: the first decision is final, approval is bound to the exact payload, requests expire after 24 hours, external sends wait 5 minutes, and an emergency stop holds everything.

## Decision

- **Approval states live in the outbox table**, not in a separate table. Each side effect has one row from request to terminal state, and the outbox check constraint lists every state.
- **Every transition is one conditional update** (`where status = ... and approval_expires_at > now and thread_id = ...`). The database picks the winner when two adults decide together, so there is no check-then-act window.
- **A decision is bound to a thread.** Each request has its own thread ID. A reply counts only in that thread, so a "כן" in another conversation decides nothing.
- **Editing replaces the thread and the hash.** An edit is allowed only while the request is awaiting approval, and it gives the request a new thread. Approvals of the old payload stop matching, because the old thread no longer belongs to the row.
- **The hash is stored, not checked at dispatch.** Each request records the SHA-256 of the payload as requested, and the approval copies it to `approved_hash`. The state machine never allows a payload change after approval, and a test checks that. We don't re-hash at dispatch: Postgres normalizes `jsonb`, so the two hashes would not match.
- **Time is passed in, never read from the database clock.** Expiry, the cancel window and the stale rule are tested without sleeping.
- **External sends get a 5-minute cancel window.** "External" means the send leaves the family, and drafts don't count. Autonomous external sends are refused in code, since V1 never allows them.
- **The emergency stop is one flag in `family_control`.** The dispatcher checks it before claiming any action, so nothing new leaves while paused. Actions already dispatching finish, as §12 requires.
- **Resume sends stale approved requests back for approval.** Requests approved more than an hour earlier, and still in the outbox, go back to awaiting approval. Autonomous actions have no thread an adult could reply in, so they are not requeued. They dispatch after resume. Stop and resume are one transaction.
- **Commands are matched in code, before any LLM call.** Stop, resume, and the approval words must be the whole message. Only the two adults on the `yalla.adults` allowlist can use them, and that setting is empty by default.

## Consequences

- Two adults deciding within the same instant produce one recorded decision, and a test runs 25 such races against real Postgres.
- An approval word outside its request's thread is refused, not passed to the LLM. A reply that gets refused is not otherwise acted on, so the adult may need to answer again in the right thread.
- Autonomous internal sends that are still queued when the stop is pressed go out after resume, without a second look. Spec §7 asks for the stale queue to be re-approved. We chose not to, because those sends have no thread to answer in. If you want them re-approved too, this decision changes.
- The approval request itself (the email that asks both adults) is not sent yet. It needs the email channel's send path, which is milestone 8 and Stage 2.
- Expired requests are only marked. Listing them in the weekly summary is not built yet.
