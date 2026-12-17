# 0014. Relative dates are resolved against the receive day, and checked for plausibility

Status: Accepted (Milestone 5)

## Context

School mail is full of relative dates: "tomorrow", "on Tuesday", "next week", and their Hebrew forms. The reader sent the model only the subject and body, so the model had no reference day and no time zone. To resolve "on Tuesday", it had to guess the year and the week. Nothing in the pipeline could catch a wrong guess: the quote check proves that the source words exist, not that the date they produce is right.

The receive time was already on `InboundMessage` but never reached the model. The Hebrew eval gate (ADR 0012) can't catch this either, because its oracle answers from the labels.

## Decision

1. **The reader passes the receive day to the model as trusted context.** `QuarantinedReader` converts `receivedAt` to a date in `Asia/Jerusalem`, the school's zone, and puts it in the instructions as "received on Tuesday 2026-12-15 (Asia/Jerusalem)". The value comes from channel metadata, not from the message, so it stays outside the `<untrusted>` block.
2. **Every resolved date comes with the words it came from.** An event's `date` needs a `dateText`, and a task's `dueDate` needs a `dueDateText`, both quoted from the message by the same rule as `source`. A date without its words rejects the output.
3. **Code checks that a resolved date is plausible.** `ExtractionParser` rejects any date more than 30 days before, or more than 366 days after, the receive day. The window is inclusive. The two limits are constants and are open to change.

The model still does the resolution. Code checks only the output.

## Consequences

- **The check is plausibility, not correctness.** It rejects nonsense such as a 2030 date for a notice received in December 2026. It cannot reject a wrong Tuesday that falls inside the window, because a wrong Tuesday is still a plausible date. That is a known gap, and it is a reason to build the deterministic resolver for common Hebrew phrases later. That would need its own record.
- **Rejecting on an out-of-window date drops the whole output**, like every other schema error. How a rejection is shown to the family is not decided here.
- **The model has to produce more JSON**: a quote per date. This costs tokens on every message with a date.
- **The window is a guess.** 30 days back allows a forwarded old notice. 366 days forward covers a school year plus a term. Revisit both once real mail is measured.
- **The eval set is unchanged, and the oracle quotes each label's date expression as its `dateText`.** The date-recall gate still tests harness wiring only. Real-model quality is measured locally, as ADR 0012 describes.
- **The check is covered by tests at both edges of the window** (`ExtractionParserTest.theWindowIsInclusiveAtBothEnds`), and the time zone by a test where the UTC and Jerusalem days differ (`QuarantinedReaderTest`).
