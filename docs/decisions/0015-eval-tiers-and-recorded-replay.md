# 0015. Eval tiers: synthetic replay in CI, real items measured locally

Status: Accepted (Milestone 7)

## Context

ADR 0012 made the Hebrew eval a CI gate, but the gate scores an oracle that answers from the labels, so it checks the harness, not a model. Three problems remain before a real model can be judged:

- **The set is too small to mean much.** At 38 of 40 correct, the 95% interval is about 84–99%. The spec asks for at least 100 labelled items.
- **Real items can't live in a public repo.** Anonymized or not, real messages must not be committed or run in public CI.
- **Live model calls don't belong in public CI.** They need a provider key, cost money, and make builds flaky.

## Decision

1. **Two tiers, one scorer.**
   - *Public synthetic tier:* invented items in `src/test/resources/eval/hebrew/`, at least 100 of them. This is the only tier that lives in this repo.
   - *Private real tier:* real items in a folder outside this repo, scored by the same code with `-Deval.dir=...`. Only the aggregate scores leave that folder.
2. **Gate on the point estimate; always print the interval.** Date recall must be at least 95%, as before. Each score is printed with its 95% Wilson interval, so a result is never read without its uncertainty.
3. **CI replays recorded outputs; it never calls a model.** A recording stores a model's output for each item, keyed by a hash of the prompt version, the model ID and the exact input (`Recordings`). Replay refuses recordings made with another prompt version, and any input change is a miss that fails the test. CI needs no key. Until someone runs a live model locally and records the public set, the replay test is skipped, and the gate is not enforced.
4. **Live runs happen locally, before a model or prompt change.** There is no nightly live run in CI. Running a provider on a public repo means a key in its CI, and that is what this decision avoids.
5. **Every prompt change bumps `QuarantinedReader.PROMPT_VERSION`.** Old recordings are then refused, not silently replayed.

## Consequences

- **Replay checks the parser and the schema path against real-shaped output**, which the oracle never did. It does not check quality. Quality is measured by the private tier, and that is where a model is chosen.
- **The gate is inert until a recording exists.** The skip is reported in every build. Until a provider is chosen (plan open item 6), the public gate only checks the harness.
- **No live recorder exists yet.** The record and replay code is tested, but a provider adapter is still to be written. Choosing it depends on the data-terms review.
- **Synthetic items may miss real mail.** The public tier can only check the harness and the parser. Real mail patterns have to come from the private tier.
- **Every change to the prompt or schema needs a re-recording,** which costs a live run before merging. That is the price of not running models in CI.
- **The version constant is manual.** A forgotten bump is caught only when the prompt text changes, because the input hash then misses. A prompt change with the same text is not caught.
