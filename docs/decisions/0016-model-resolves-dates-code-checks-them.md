# 0016. The model resolves relative dates, and code only checks them, until real measurements say otherwise

Status: Accepted (Milestone 5)

## Context

ADR 0014 gave the model the receive day and required each date to quote its words, and code now rejects dates outside a window. That leaves an open question: who turns "ביום שלישי הקרוב" into a calendar date, the model or a deterministic resolver in code?

A resolver in code would be exact where it applies, but Hebrew relative dates have many forms: "מחר", "ביום שלישי", "ביום שלישי הקרוב", "בשבוע הבא", "עד סוף החודש". Some are ambiguous. "ביום שלישי" can mean the next Tuesday or the one this week. Each form would need its own rules and test cases, and no real school mail has been measured yet to show which forms actually occur.

## Decision

1. **The model resolves relative dates.** It gets the receive day (ADR 0014) and returns a date plus the quoted words it came from.
2. **Code checks, and does not resolve.** It enforces the quote rule, and it rejects dates outside the plausibility window.
3. **A deterministic resolver is deferred, with a trigger.** One is built only when the private real-item set (ADR 0015) shows date errors that the window cannot catch, meaning wrong dates inside the window, at a rate that puts the 95% date gate at risk. That decision goes in a new record.

## Consequences

- **A wrong date inside the window passes.** A Tuesday one week off is plausible, so the check cannot catch it. The private real-item tier is the only place this gets measured, which means the trigger depends on that set existing.
- **The trigger depends on a live run.** Until a provider is chosen and the private set is labelled, nothing measures this, and the deferral is a bet, not a result.
- **No Hebrew date grammar to maintain now.** The cost of the model approach is tokens and model dependence, not code.
- **Rejected alternative: code-only resolution now.** It would be exact where it covers a phrase, but it would need a full Hebrew grammar before there is any real data, and it would still need the model for everything it doesn't cover.
- **Rejected alternative: trust the model with no window.** That lets nonsense through, such as a 2030 date for a notice received in December 2026.
