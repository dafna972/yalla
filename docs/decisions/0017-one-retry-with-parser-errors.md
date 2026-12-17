# 0017. A rejected extraction gets one retry, with the parser's errors and nothing else

Status: Accepted (Milestone 5)

## Context

The parser rejects the whole output on one error (ADR 0010). Hebrew output, word-for-word quotes, and niqqud or bidi marks make some rejections likely, and a rejected school notice is the worst failure for this product. Before this decision, a rejection was final, and nothing read it.

## Decision

1. **At most two model calls per message.** If the first output is rejected, `QuarantinedReader` calls the model once more. If that answer is rejected too, the message is rejected. There is no third call.
2. **The retry gets the parser's errors and nothing else.** The message is quoted as before. The errors go in a `<errors>` block after it, along with an instruction that the block is data. The retry adds no hints about the content.
3. **The error block is cleaned before it is sent.** Errors can repeat field names from the model's own output, so angle brackets and control characters are removed, each error is cut to 200 characters, and at most 10 are sent. Otherwise a crafted field name could close the block early.
4. **Both answers pass the same checks.** The retry is judged by the same schema and quote rules. Nothing from the first answer is used, even when only part of it was wrong.

## Consequences

- **Each rejected message costs two calls.** The rejection rate has to be measured on real output before this cost is accepted (ADR 0015's live run).
- **The errors are not fully trusted.** They include keys from the model's output, and the cleaning limits what they can do but does not remove them. The model still reads the message it was already reading, so this does not widen what the model sees.
- **The retry isn't recorded separately yet.** The replay key covers the retry's exact input, so a replay of a message whose first answer was rejected needs the retry recorded too. A miss fails with the usual message.
- **Rejection rate is not counted yet.** The retry makes a rejection rarer, but without a counter we can't see how often it happens or whether the retry helps. That counter is the next step.
- **Rejected alternative: retry until valid.** That can loop and multiply cost without a bound.
- **Rejected alternative: retry with the message text repeated.** It gives no information about what failed.
