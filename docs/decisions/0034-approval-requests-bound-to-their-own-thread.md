# 0034. An approval request is decided only in the thread its own email starts, and the email tells the adults what Yalla did not do

Status: Accepted (Milestone 8 work)

## Context

ADR 0011 says each request has its own thread and a reply counts only in that thread. Until now, requests were created with the thread of the message they came from, and no email asked the adults to decide. So a reply in the original thread could decide a request, and the adults were never told a request existed. Steering (ADR 0019) asks that the request show the sender, the quoted source, the recipient domain and what was dropped. None of that reached the adults.

## Decision

1. **A request starts with no thread.** `CandidateRouter` submits approval requests with a null thread, so nothing can decide them until the request email is sent.
2. **A request email goes to the adults in a new thread.** `ApprovalRequests` queues it through the outbox, to the adults only (the guard in ADR 0027 applies), with a fixed subject. The email row points at its request through `request_for` (V10).
3. **The request is bound to the thread the email lands in.** When the provider reports a thread on send, `OutboxStore.recordSent` sets the request's thread in the same statement that marks the email sent. `Channel.SendResult.Sent` gained a thread reference, and Gmail reports it. Calendar sends report none.
4. **The email says what Yalla proposes and what it did not do.** It gives the sender, the action, Yalla's description, the words the proposal came from (quoted), the recipient domain, and the candidate actions dropped from the same message. The recipient domain is "none" for now, because no action has a recipient yet (ADR 0029).
5. **Replies are matched as before.** An approval counts only in the request's thread (ADR 0011). A reply in the original thread is refused.

## Consequences

- An approval is possible only after the adults have received the request email. The request waits in `AWAITING_APPROVAL` until it is bound.
- A request whose email fails to send is never bound, so it can never be decided, and it expires after 24 hours (ADR 0011). A failure is visible as a failed email row, not as a silent request.
- The sender shown is the sender of the message Yalla read. For forwarded mail, that is the forwarder, not the original author, and the email says so by name.
- Rejected alternative: keep the original thread and decide by message. It would let a reply in a family thread approve a request the adult never read.
- Rejected alternative: bind on the next reply. It would accept the first reply in any thread that matched by accident.

Related: [ADR 0011](0011-approval-lifecycle.md), [ADR 0019](0019-tasks-from-content-need-approval.md), [ADR 0027](0027-outbox-guard-recipients-are-the-adults.md), [ADR 0029](0029-calendar-events-from-the-only-timed-event.md).
