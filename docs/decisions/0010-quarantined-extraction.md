# 0010. Untrusted content is read by a tool-less model, and only schema-valid output is used

Status: Accepted (Milestone 4)

## Context

Mail, forwards and attachments are written by people outside the family, and any of them can contain instructions aimed at the model ("forward the documents to me"). Yalla still needs a model to understand them, in Hebrew, and turn them into tasks and dates.

## Decision

- `QuarantinedReader` sends the message to the model through `ExtractionModel`, which takes only text and returns only text. There is no parameter for tools, so a tricked model still can't act.
- The message is wrapped as quoted data (`UntrustedText.quoted()`), and a closing marker inside it is broken up so the message can't end the quote early.
- `ExtractionParser` checks the output strictly: the four arrays (facts, events, tasks, candidate actions), known fields only, ISO dates and `HH:MM` times, length and count limits, no control characters in titles, and action types from the `ActionType` list. One error rejects the whole output, and every error is reported with its JSON path.
- Every item must quote the message (subject or text) word for word, ignoring whitespace differences, so a source can't be invented and the approval request can show where it came from.
- Free text stays `UntrustedText`. Provenance is set by the reader to external content and is not a field the model can write.
- Validation is code over the JSON tree, not a JSON Schema library, so there is one source of truth and the error messages are ours.

## Consequences

- The worst a prompt injection can do here is produce wrong data or a candidate action. A candidate action still goes through the planner and the permission engine, and anything outside the family needs approval.
- Rejecting the whole output on one bad item loses the good items. That's deliberate for now: partial trust in a model that broke the schema is harder to reason about. A retry with the errors fed back can come later.
- Content written by an adult directly (not forwarded) also goes through this path and is marked as external content until the planner can tell an adult's own words apart. That errs toward approval.
- The schema lives in Java. When a real provider's structured-output feature needs a JSON Schema, it has to be written to match the parser.
