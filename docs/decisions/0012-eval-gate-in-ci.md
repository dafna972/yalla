# 0012. The Hebrew eval gate runs in CI against labelled outputs, and real models are measured locally

Status: Accepted (Milestone 7)

## Context

Spec §13 says the labelled Hebrew set drives model selection and runs in CI as a regression gate. Dates and deadlines must be correct on at least 95% of the set. CI runs `./mvnw -B verify` on every push.

Two constraints conflict. A real model call needs a provider key, and the repo must hold no secrets (spec §11, the public-repo rules). And no provider has been chosen yet: that needs a benchmark and a check of data terms (open item 6).

## Decision

- **The set is synthetic.** Its 37 items are invented Hebrew and English messages with labels: the dates a message states, and the actions it asks for. Each label's source must quote the message word for word, the same rule the reader enforces, and `EvalSet` checks this on load.
- **The gate is a test.** `HebrewEvalTest` runs in `verify`, so CI fails when recall drops below 95%. It needs no workflow change.
- **CI scores an oracle, not a model.** The oracle answers each item from its own labels, through the real `QuarantinedReader` and `ExtractionParser`. This checks the labels, the schema path and the scorer. It does not measure model quality, and the test says so.
- **The gate is shown to fail.** A degraded oracle drops the dates on every second item. Recall falls to about 57%, and the test asserts that the gate trips.
- **Real quality is measured locally.** A provider is wired in later, run from a developer machine with its own key, against this set. That benchmark decides the provider (open item 6). Its results are not committed as CI evidence.
- **Scoring is by date value, not by position.** A label counts as found if the extraction holds a date with that value, as an event date or a task due date. Wrong extra dates lower precision, which is reported but not gated.

## Consequences

- The CI gate guards the harness and the parser path. It cannot catch a model that gets worse. Until a provider runs against this set, the 95% target has not been tested on any model.
- Relative dates ("מחר", "ביום שלישי הבא") are not in the set. The reader's prompt has no reference date yet, so relative dates cannot be resolved correctly. This is a known gap for the Stage 2 eval, and the set needs items for it.
- The set is small on purpose (the plan asks for about 30–40 items). Spec §13 asks for at least 100 real, anonymized items for Stage 2. Those need real data, which must stay out of this public repo.
