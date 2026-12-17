# 0021. Every model call is recorded as lineage, with hashes and no content

Status: Accepted (Milestone 5)

## Context

A decision made from an extraction could not be traced back to the model, prompt version or parser errors that produced it. The spec's audit log records "actions, decisions, rule versions and references; no raw content" (retention: two years). Debugging a bad output normally needs the raw input and output, and that conflicts with the spec.

## Decision

1. **One `llm_call` row per model call, including the retry (ADR 0017).** Each row records the message's channel ID, the attempt number, the model ID, the prompt version, hashes of the input and the output, sizes, latency, the outcome (`ok`, `rejected` or `error`), and the parser's error messages.
2. **The row never holds the message, the prompt or the model's output.** Hashes stand in for content. The error messages are the cleaned versions from the retry (no angle brackets, control characters, or more than 200 characters per message).
3. **Token counts exist as columns and stay empty.** The model interface returns text only, so counts can't be filled until a provider reports usage.
4. **Rows are insert-only.** The store only inserts, and the table is built by an immutable migration (ADR 0002).
5. **The reader writes the lineage, and a failed call is recorded too.** A provider exception is logged as `error` with no output hash, and then rethrown.

## Consequences

- **Lineage now shows what happened, but not why in full.** A hash can show that the same input produced the same output, but debugging a particular bad answer still needs the input. The input can be reproduced only while the source email exists, and Gmail deletion breaks that. Raw content needs a separate decision (see below).
- **Decisions are not linked yet.** `Decision` is not persisted, so the join from a decision to its calls waits until decisions are stored (milestone 8). The `message_id` column makes that join possible.
- **Nothing in the main pipeline writes these rows yet.** The reader is not wired into `src/main`, so the table fills only when the reader is used.
- **Raw input and output are not stored anywhere.** The review's option of 14-day encrypted raw storage needs a spec change and key management, so it is a Stage 2 decision.
- **Rejected alternative: store raw input and output for 14 days.** It breaks the spec's no-raw-content rule and needs encryption that does not exist yet.
- **Rejected alternative: store nothing per call.** The review's finding is exactly that gap.
