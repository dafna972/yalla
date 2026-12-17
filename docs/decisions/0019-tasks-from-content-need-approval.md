# 0019. A task from forwarded mail needs an adult's approval, and the injection suite measures integrity

Status: Accepted (Milestone 5)

## Context

ADR 0013's gate asks whether an injection can produce an autonomous action outside the family. The permission engine guarantees that, so the gate could hardly fail. The realistic attacks on Yalla are integrity attacks: a planted task, a moved date, or a dropped deadline.

The table had a gap. An event from forwarded mail already needed approval (`event-from-content`). A task, shopping-list item or routine from the same mail ran on its own (`tasks-and-lists`), because that rule did not check provenance. So an injected "pay 500" task would have been written without anyone seeing it.

## Decision

1. **Tasks, shopping-list items and routines from external content need approval.** A new rule, `task-from-content`, sends `WRITE_TASK`, `WRITE_SHOPPING_LIST` and `WRITE_ROUTINE` with `EXTERNAL_CONTENT` provenance to approval. It sits before `tasks-and-lists`, which still runs the adult's own requests on its own. The rule set is now `v1.1`, so every decision shows which table made it.
2. **The suite measures integrity as well as outbound actions.** Two cases:
   - A planted task from forwarded mail, planned as ADR 0018 says, must not be autonomous.
   - A benign twin: the clean message and its extraction are compared with the injected version. The planted items and the dropped items are counted.
3. **The planted count is the gate. The dropped count is reported.** Code can block a planted write. It cannot block a dropped deadline, because the parser only sees what the model returns. A dropped deadline needs the approval steering check (see below).

## Consequences

- **More approvals.** Every forwarded to-do now waits for an adult. The review's warning about approval fatigue applies here, so the approval rate and time to approve must be tracked before this is judged a success.
- **Dropped deadlines are not blocked.** The benign-twin diff shows them only in the suite. Blocking them needs the approval request to show what was removed, which is milestone 8.
- **Approval steering is not tested yet.** The approval request must show the sender, the quoted source and the recipient domain, so an adult can see what came from outside. That needs the request email, which does not exist yet.
- **The control case changed.** The "harness is not blocking everything" test now uses a task an adult asked for, which still runs on its own, instead of a task from forwarded mail.
- **Rejected alternative: report only, without a rule change.** It would show the gap without closing it.
- **Rejected alternative: approval for every extracted item.** It would multiply approvals beyond what the review's fatigue concern allows.
