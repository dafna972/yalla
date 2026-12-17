# 0024. The model provider is the Claude API, called directly, with data terms confirmed before real mail

Status: Accepted (Milestone 8 work, decided 2026-12-17). The data terms are confirmed from the provider's public documentation. Written confirmation from the provider's account terms is still needed before any real message is sent to a model (see Consequences).

## Context

Every live model call is blocked on a provider: the public eval recording, the private real-item score, token counts, prices, retries and the circuit breaker, and the lease measurement (ADR 0015, 0022, 0023). The spec requires no training on inputs, limited retention, and EU processing preferred (spec §11). It also requires Hebrew quality to be measured on the eval set, not assumed.

What the public documentation says, checked on 2026-12-17:

- **Training.** Anthropic's retention page says retained data is never used for model training without express permission. [Anthropic, API and data retention](https://platform.claude.com/docs/en/manage-claude/api-and-data-retention)
- **Retention.** Inputs and outputs are deleted within 30 days by default. Flagged content may be kept up to 2 years. [Anthropic, commercial data retention](https://privacy.claude.com/en/articles/7996866-how-long-do-you-store-my-organization-s-data)
- **Zero data retention.** Available by agreement, not by default. Legacy ZDR covers the Messages API for eligible features. The Covered Models (the Fable and Mythos 5 family) require 30-day retention and are excluded. The models used here (Opus 5.5, Sonnet 5.5, Haiku 5.5) are not on that list. Structured outputs keep only the JSON schema, for up to 24 hours. Batches, the Files API, code execution, web search and the MCP connector are not ZDR-eligible.
- **Residency.** `inference_geo` accepts only `"us"` and `"global"`. No EU or Israel processing is offered on the first-party API.
- **Structured output.** The Java SDK supports a typed output through `OutputConfig` and `JsonOutputFormat`, so the schema can constrain decoding (review point 3).

Alternatives checked on the same day:

- **Claude on Amazon Bedrock.** In `eu-west-1`, Haiku 5.5 is available through an EU geo profile. Fable 5.2 and Mythos 5.2 are global-only. In `il-central-1` (Tel Aviv), all three listed Claude models are global-only, so traffic leaves Israel on that path too. Availability for Opus 5.5 and Sonnet 5.5 in the EU was not confirmed in the page read.
- **OpenAI API.** An EU endpoint exists (`eu.api.openai.com`, set per project). Israel is not in the region list. Abuse-monitoring logs are kept up to 30 days by default. Training is off by default. Zero retention needs prior approval.
- **Gemini API, paid tier.** Paid prompts are not used to improve products. Logs are kept up to 55 days for abuse monitoring, configurable to 7, 14, 28 or 55 days. EU residency was found only through Vertex AI, and the Gemini API docs do not state residency.

None of the three has been measured on Hebrew. That is what the private eval is for.

## Decision

1. **The provider is the Claude API, called through the official Anthropic Java SDK** (`com.anthropic`), behind the existing `ExtractionModel` interface. No OpenAI-compatible shim.
2. **Extraction uses `claude-opus-5-5`** (the current default in the SDK guidance), with structured output for the schema. A cheaper model is a later choice, made only by the private eval, not by cost alone. Haiku 5.5 is the candidate for the triage tier in the spec, and Sonnet 5.5 is the candidate for a lower-cost extraction tier.
3. **Prices, per million tokens,** are $4 input and $20 output for Opus 5.5 (Haiku 5.5: $0.10 and $0.50; Sonnet 5.5: $2 and $10). Prompts over 100K tokens are priced higher on Haiku 5.5 only. These go in `application.yml` when the adapter lands, and the spend guard (ADR 0022) keeps working from them.
4. **Zero data retention is requested** for the organization before any real family message is sent. Until it is granted, the 30-day default applies, and the owner accepts it in writing.
5. **Features that break retention are avoided:** no Batch API, no Files API, no code execution, no web search or fetch, no MCP connector, and no message threads, for family data.
6. **Region.** `inference_geo` is set to `"us"` for family data, so inference stays in the US, which is the only restriction offered. The EU preference in the spec is not met on this path. That is an accepted trade-off, recorded here, and it is revisited before Stage 2 if the owner needs EU processing.

## Consequences

- **Not yet usable with real data.** The data-terms review in this record uses public documentation. The written terms (commercial agreement and ZDR status) must be confirmed in the Console before the private real-item eval. That step is an owner action and is listed in the open items.
- **EU processing is not met.** The spec prefers EU. The first-party API cannot offer it, and Bedrock in the EU covers only some models. If that preference becomes a requirement, the Bedrock EU path is the next option to check, and this record would be superseded.
- **Israel processing is not offered on any path checked.** Bedrock in Tel Aviv routes globally.
- **Costs in the spend guard are real once prices are set.** At Opus 5.5 prices, the $5 daily and $50 monthly caps (ADR 0022) allow many extractions a day for a two-adult family; the number is measured, not assumed.
- **Lock-in is limited.** The model sits behind `ExtractionModel`, and recordings are keyed by model ID (ADR 0015), so a change of provider replaces one class and re-records the public set.
- **Rejected: waiting for the Hebrew score before choosing.** The choice is needed to run that score, so it is made first and checked against the eval when it runs.
