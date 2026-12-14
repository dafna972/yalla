# 0006. Retries with full-jitter backoff, and a DEAD status

Status: Accepted (Milestone 2)

## Context

A failing job shouldn't retry immediately, forever, or in lockstep with every other job that failed during the same outage. A job that crashes its worker every time must not loop forever.

## Decision

- `fail(job, error)` re-queues the job with `run_at` pushed back by **exponential backoff with full jitter** (a random delay between 0 and a doubling ceiling, capped), or marks it `DEAD` on the last attempt. It's one conditional update, fenced like `complete`.
- `max_attempts` is stored on each row at enqueue, so the database can enforce it without the worker.
- Every claim counts as an attempt. Before claiming, jobs whose lease expired on their last attempt are marked `DEAD`. This stops jobs that crash their worker every time.
- `DEAD` is a status on the same row, not a separate table.
- The random source is an injected `DoubleSupplier`, so tests get exact delays.

## Consequences

- Jobs that failed together don't retry together.
- Dead jobs keep their full history and can be re-run with one update. They stay out of the claim index.
- Backoff timing is the same for every job type, and only the limit is per type.
