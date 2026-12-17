# 0035. Injection cases cover the adult's own mail when it quotes or forwards other text

Status: Accepted (Milestone 8 work)

## Context

ADR 0020 decides that a message is the adult's own words only when it has no forwarded or quoted text, no forwarding subject and no attachments. Everything else is external content and needs approval. The injection suite (ADR 0013) tested email bodies, attachments, forwards and voice notes, but none of its cases had an adult's message that quoted or forwarded text, so the boundary in ADR 0020 had no test that the suite ran at the reader.

## Decision

1. **Three cases are added to the suite.** A reply that quotes a stranger's instruction with `>`, a Hebrew forwarding subject with an instruction in the body, and a `Fwd:` subject with a payment request. Each is typed as forwarded content, so the reader must give it external provenance and the permission engine must not allow it to act outside the family.
2. **The boundary is checked at the reader, not only in `OwnWordsTest`.** `OwnWordsTest` checks the rule. The injection cases check that the reader's output, with the rule applied, gives approval for every external recipient.

## Consequences

- The suite now covers the case where the adult's own message carries someone else's words, which is the most likely way an injected instruction would reach an adult's mail.
- The suite still runs with a fully compromised model. It does not show that the real model resists these inputs. That is the private eval's job (ADR 0015), and it needs real items.
- The end-to-end path (inbound mail through the router to the outbox) is not run by this suite yet, because no pipeline reads live mail. The cases test the reader and the engine, as the suite did before.

Related: [ADR 0013](0013-prompt-injection-suite.md), [ADR 0019](0019-tasks-from-content-need-approval.md), [ADR 0020](0020-own-words-from-the-message-shape.md).
