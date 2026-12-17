# 0030. The Claude adapter sends no tools, constrains output with the extraction schema, and stops calling after repeated failures

Status: Accepted (Milestone 8 work). The adapter is built and tested against a local stand-in for the API. It is not yet the model the app uses, because a live call needs the API key (open-items).

## Context

ADR 0024 chose the Claude API, called through the official Java SDK, behind `ExtractionModel`. Three things were still missing: the adapter itself, structured output (review point 3), and the provider-aware retry and circuit breaker (ADR 0022). Token counts from the response were not recorded, so the spend guard (ADR 0022) could only estimate them from character counts.

## Decision

1. **`ClaudeExtractionModel` implements `ExtractionModel`.** The instructions go in the system prompt, the quoted message is the only user turn, and no tools are passed. This keeps the quarantine from ADR 0010: the model reads untrusted text and has nothing it can call.
2. **Output is constrained to the extraction schema.** `extraction-schema.json` is sent as structured output (`json_schema`). The schema lists the fields the parser accepts and the allowed action types. The parser still checks every answer, because a schema constrains the shape, not the quotes or the dates (ADR 0010, ADR 0014).
3. **Token counts are carried through the lineage.** `ExtractionModel.reply` returns the text with the provider's input and output counts. `QuarantinedReader` writes them to `llm_call`. A model that reports no counts uses the default method and records them as empty, so the spend guard keeps its estimate for that case.
4. **The SDK retries transient errors, and the adapter counts whole calls.** The client's retry count is set in the builder. A call that still fails after those retries counts as one failure.
5. **The circuit breaker opens after a set number of failures in a row.** It opens for a cooldown, and then one call is allowed through. A success closes it, and a failure opens it again at once. While it is open, no request is sent, and `ModelUnavailableException` is thrown. The default values are set when the adapter is wired, not here.
6. **Nothing is wired into the application yet.** No Spring bean creates the client, because the client needs the API key and no live call has been made. The live run is the step that adds the bean.

## Consequences

- The adapter can be tested with no key and no network. The tests check what is sent (model, system prompt, schema, no tools), what comes back (text and counts), and that the breaker stops requests.
- The schema and the parser can disagree. A field that the schema allows and the parser rejects costs one rejected call, and the retry (ADR 0017) absorbs some of that. The schema is kept to the parser's fields for this reason.
- Opus 5.5 is the default, as ADR 0024 records. The model name is a constructor argument, so the private eval can try another tier without a code change.
- Rejected alternative: typed Java output classes through the SDK. They would need a Java class for the whole extraction and would bypass the parser's own checks.
- Rejected alternative: count failures per message rather than per call. A breaker is about the provider, and one bad message should not stop the others.

Related: [ADR 0010](0010-quarantined-extraction.md), [ADR 0017](0017-one-retry-with-parser-errors.md), [ADR 0021](0021-llm-call-lineage.md), [ADR 0022](0022-llm-cost-and-call-limits.md), [ADR 0024](0024-model-provider-claude-api.md).
