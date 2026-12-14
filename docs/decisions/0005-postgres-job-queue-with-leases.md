# 0005. Job queue in Postgres with leased claims and fencing

Status: Accepted (Milestone 2)

## Context

Yalla needs background jobs (reminders, summaries, dispatches). A job should be saved in the same transaction as the change that causes it, and the volume is small.

## Decision

- The queue is the `job` table, not an external broker.
- Workers claim with `FOR UPDATE SKIP LOCKED`, so parallel workers take different jobs instead of waiting on the same row.
- A claim is a lease (`locked_until`). If a worker dies, the lease expires and the job is claimed again.
- Lease times come from the database's `now()`, so app instances with drifting clocks agree.
- The attempt number is a fencing token: `complete` and `fail` apply only `where attempts = :attempt`, so a worker whose lease expired can't finish a job someone else re-claimed.
- A partial index covers only `QUEUED` and `RUNNING` jobs.

## Consequences

- A job and its cause commit together, and there's no extra service to run.
- Delivery is at least once, so handlers must be idempotent. Side effects get that guarantee from the outbox ([0004](0004-outbox-for-side-effects.md)).
- The claim index stays small however much history builds up.
