# Architecture decision records

One file per decision: the context, what was decided, and what it costs. Records are not edited once accepted. If a decision changes, add a new record that supersedes the old one, and mark the old one's status.

| # | Decision | Milestone |
| --- | --- | --- |
| [0001](0001-container-build-and-ci.md) | Multi-stage Docker build, non-root user, two CI jobs | 1 |
| [0002](0002-flyway-migrations.md) | Schema changes are immutable Flyway migrations | 2 |
| [0003](0003-real-postgres-in-tests.md) | Tests run against real Postgres with Testcontainers | 1 |
| [0004](0004-outbox-for-side-effects.md) | Every external side effect goes through an outbox | 2 |
| [0005](0005-postgres-job-queue-with-leases.md) | Job queue in Postgres with leased claims and fencing | 2 |
| [0006](0006-retries-backoff-and-dead-jobs.md) | Retries with full-jitter backoff, and a DEAD status | 2 |
| [0007](0007-provider-interfaces-and-simulators.md) | Google behind small interfaces, tested with simulators | 3 |
| [0008](0008-inbound-sender-authentication.md) | Trust inbound mail only with an aligned DKIM pass | 3 |
| [0009](0009-deterministic-permission-engine.md) | A deterministic permission engine decides every action | 4 |
| [0010](0010-quarantined-extraction.md) | Untrusted content is read by a tool-less model, and only schema-valid output is used | 4 |
| [0011](0011-approval-lifecycle.md) | Approvals are conditional state changes, bound to a thread and a payload hash | 6 |
| [0012](0012-eval-gate-in-ci.md) | The Hebrew eval gate runs in CI against labelled outputs, and real models are measured locally | 7 |
| [0013](0013-prompt-injection-suite.md) | The prompt-injection suite assumes a fully compromised model and checks every recipient class | 5 |
| [0014](0014-date-resolution-against-receive-day.md) | Relative dates are resolved against the receive day, with the quoted words and a plausibility window | 5 |
| [0015](0015-eval-tiers-and-recorded-replay.md) | Eval tiers: synthetic replay in CI, real items measured locally, gate on the point estimate with its interval | 7 |
| [0016](0016-model-resolves-dates-code-checks-them.md) | The model resolves relative dates and code only checks them, until real measurements say otherwise | 5 |
| [0017](0017-one-retry-with-parser-errors.md) | A rejected extraction gets one retry, with the parser's errors and nothing else | 5 |
| [0018](0018-deterministic-planner.md) | The planner is deterministic code: a fixed table decides recipients, and no model sees untrusted text on the way to an action | 5 |
| [0019](0019-tasks-from-content-need-approval.md) | A task from forwarded mail needs an adult's approval, and the injection suite measures integrity | 5 |
| [0020](0020-own-words-from-the-message-shape.md) | A direct mail from an adult is the adult's own words; a forward, a quote or an attachment is external | 5 |
| [0021](0021-llm-call-lineage.md) | Every model call is recorded as lineage, with hashes and no content | 5 |
| [0022](0022-llm-cost-and-call-limits.md) | Model calls are limited by a daily and monthly spend guard; retries and leases are sized for the model | 5 |
| [0023](0023-llm-job-lease.md) | An LLM job's lease is 120 seconds, and it must be longer than the 60-second call timeout | 5 |
| [0024](0024-model-provider-claude-api.md) | The model provider is the Claude API, called directly, with data terms confirmed before real mail | 8 |
| [0025](0025-normalize-before-the-quote-check.md) | Source and excerpt are normalized before the quote check, and the stored excerpt keeps the model's characters | 8 |
| [0026](0026-measurement-is-a-query.md) | Rejection counts and approval metrics are queries over lineage and the outbox, and approval time uses the application clock | 8 |
| [0027](0027-outbox-guard-recipients-are-the-adults.md) | The outbox refuses any email that is not addressed only to the adults, and fails closed | 8 |
| [0028](0028-candidate-router-counts-every-drop.md) | Candidate actions go through the router, and every one that does not run is counted | 8 |
| [0029](0029-calendar-events-from-the-only-timed-event.md) | A planned event goes to the calendar only when the message holds exactly one timed event | 8 |
| [0030](0030-claude-adapter-structured-output-and-breaker.md) | The Claude adapter sends no tools, constrains output with the extraction schema, and stops calling after repeated failures | 8 |
| [0031](0031-rejection-notice-to-the-adults.md) | A rejected message gets a fixed notice to the two adults, in its own thread | 8 |
| [0032](0032-provenance-recorded-on-approval-requests.md) | Every outbox action records its provenance, and the approval metrics split by it | 8 |
| [0033](0033-decisions-joined-to-llm-calls-by-message.md) | A message's model calls, drops and actions are joined by its channel message ID | 8 |
| [0034](0034-approval-requests-bound-to-their-own-thread.md) | An approval request is decided only in the thread its own email starts, and the email tells the adults what Yalla did not do | 8 |
| [0035](0035-adults-quoted-or-forwarded-text-is-external.md) | Injection cases cover the adult's own mail when it quotes or forwards other text | 8 |
| [0036](0036-stage-2-on-one-small-server.md) | Stage 2 runs the Compose stack on one small server, and the managed AWS design is kept for when it is needed (proposed) | Stage 2 |

Template for a new record:

```markdown
# NNNN. Title

Status: Accepted (Milestone N)

## Context
## Decision
## Consequences
```
