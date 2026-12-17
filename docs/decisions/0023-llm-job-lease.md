# 0023. An LLM job's lease is 120 seconds, and it must be longer than the 60-second call timeout

Status: Accepted (Milestone 5). The settings and the startup check are built. The job itself is built with the provider adapter.

## Context

The queue claims a job with a lease (ADR 0005). If a job runs longer than its lease, another worker can claim it, and the job runs twice. Fencing keeps the database correct, but the model call is paid for twice. A model call can take 30–60 seconds (the CTO review's finding 8), and a lease shorter than the call lets that happen. The general queue has no LLM-specific lease.

## Decision

1. **LLM jobs are claimed with their own lease, 120 seconds by default**, configured as `yalla.llm.job-lease-seconds`. The value is a placeholder until measured latency exists.
2. **Each model call has a timeout, 60 seconds by default**, configured as `yalla.llm.call-timeout-seconds`. A call that exceeds it is abandoned and recorded as an error (ADR 0021).
3. **The application refuses to start unless the lease is longer than the timeout.** A missing or zero timeout is refused too. The check runs in the settings record, so a bad value fails at startup, not on the first job.
4. **No database transaction stays open across a model call.** That was already a project rule (CLAUDE.md), and the lease depends on it, because a held transaction would block the lease's own renewal.

## Consequences

- **120 seconds is a guess.** It gives room above the review's 30–60 second figure, but it has not been measured. Once real latency exists, the lease should be set from the observed 95th percentile plus margin, and this record updated.
- **A call longer than 60 seconds is abandoned, not retried.** Its retry follows the rules in ADR 0022, and a job that keeps timing out pauses instead of looping.
- **The lease covers the call, not the whole job.** A job with a retry makes two calls, so its total run can be longer than one lease. The retry claims a fresh lease, and fencing protects the commit.
- **The check protects against one mistake only.** It stops a lease set shorter than the timeout. It does not stop a lease that is long enough but still too short for a slow provider.
- **Rejected alternative: extend the lease during the call.** It needs a heartbeat that holds a connection or a second transaction, and the project rules forbid holding a transaction across a call.
- **Rejected alternative: use the general queue's lease.** It is not sized for model calls.
