# 0022. Model calls are limited by a daily and monthly spend guard, and retries and leases are sized for the model

Status: Accepted (Milestone 5). The spend guard is built. The lease and retry rules are built with the provider adapter, once a provider is chosen.

## Context

Spec §14 sets a monthly LLM budget of $20–50 with a daily token cap and an alert at 70%. The review (point 8) asks for the same in code, plus rules for how LLM jobs use the queue. No LLM job exists yet, and the reader is not wired into the pipeline. No provider has been chosen, so no price per token is known.

## Decision

1. **A spend guard runs before every model call (built).** It estimates the spend of the last 24 hours (rolling) and of the current calendar month (UTC), from `llm_call` (ADR 0021), and adds the projected cost of the call. The projection assumes the output is as large as the input, which errs high.
   - Above the daily cap, or the monthly cap, the call is refused and nothing is sent.
   - At 70% of either cap, a warning is logged.
   - Input above a per-call limit (20,000 characters by default) is refused.
   - The reader checks the guard before the retry too.
2. **The caps and prices are configuration, not code.** The defaults are $5 a day and $50 a month, which are the owner's numbers. Prices per million tokens are empty until a provider is chosen, and an empty price blocks every call. That is deliberate: the guard fails closed.
3. **Until a provider reports token counts, cost is estimated from characters.** Two characters per token is the proxy, which deliberately overstates tokens for Hebrew. Once counts are reported, the same check uses them.
4. **An LLM job gets its own, longer lease (planned with the job type).** The lease covers the slowest expected call, sized from observed latency. No database transaction stays open across a model call, which the project already requires.
5. **Retries are classified (planned with the provider adapter).** Timeouts, 429 and 5xx are retried with the provider's `Retry-After` when present. Other errors go straight to dead. A circuit breaker per provider pauses LLM jobs after repeated failures and leaves the rest of the queue running.
6. **No cache of model output (decided).** A cache would store the model's output, which ADR 0021 forbids. Reruns are deterministic through the eval recordings instead.

## Consequences

- **A call refused by the guard pauses the job.** The message waits until spend falls or the caps change. This is intended, and it needs a visible state in the queue, which does not exist yet.
- **Estimates are approximate.** The guard works from characters until a provider reports tokens, and from the current prices, not the prices in force when each call was made. After a price change, historical estimates move too. A store-time cost column would fix that and is left for later.
- **The rolling 24-hour window and the calendar month differ at the boundaries.** A call can be allowed in one part of the day and refused an hour later, which is what a rolling window does.
- **The alert is a log line.** The spec's CloudWatch alarm needs Stage 2 infrastructure.
- **The lease and retry rules are not enforced yet.** They are decided, so they cannot be dropped by accident, and the provider adapter is where they get built.
- **Rejected alternative: a fixed character cap instead of dollars.** It would need a price conversion anyway, and the owner's limits are in dollars.
- **Rejected alternative: a cache.** See decision 6.
