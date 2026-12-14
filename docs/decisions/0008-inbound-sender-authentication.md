# 0008. Trust inbound mail only with an aligned DKIM pass

Status: Accepted (Milestone 3)

## Context

Anyone can write any `From` line. Yalla must act only on mail from the family's allowlisted adults, and untrusted mail must never reach the LLM, because it is a prompt-injection vector.

## Decision

`SenderCheck` accepts a message only if all of these hold:

1. Exactly one `From` header, with an allowlisted address.
2. The **topmost** `Authentication-Results` header, written by the trusted receiving server (`mx.google.com`), reports `dkim=pass`. Headers lower down could have been written by the sender.
3. The DKIM domain (`header.d=` or `header.i=`) matches the `From` domain.

SPF alone is not accepted, because it checks the envelope sender, not `From`. Approval replies are matched to their request by thread, not by links, because email security scanners open links automatically.

## Consequences

- Forged `From`, a valid signature from another domain, and a planted `Authentication-Results` header are all rejected. Each has a fixture.
- Rejected mail is logged and dropped before any processing.
- Yalla relies on Google's verdict and doesn't verify signatures itself.
