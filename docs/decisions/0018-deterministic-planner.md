# 0018. The planner is deterministic code, and no model sees untrusted text on the way to an action

Status: Accepted (Milestone 5). The planner table is built (Milestone 8 work); the pipeline that calls it is not.

## Context

A candidate action from the quarantined reader (ADR 0010) becomes a `ProposedAction` for the permission engine (ADR 0009). Something has to fill in the recipient class, sensitivity, provenance and reversibility, and the candidate names no recipient. That step is the planner. ADR 0010 says candidate actions "go through the planner", but the planner was not written down anywhere, and the injection suite (ADR 0013) cannot be designed without knowing who picks the recipient.

The alternative was a second model that plans from references such as `$task_3.title`, so it never sees the text. That is a privileged model call, it would need its own evaluation, and the reference scheme would have to be exact.

## Decision

1. **The planner is code, with no model call.** It takes a candidate action's type and the extraction's provenance, and returns a `ProposedAction`, or nothing.
2. **Every attribute comes from a fixed table, never from the message.** The table maps each `ActionType` to its recipient class, sensitivity and reversibility. The table is reviewed like the rules in `V1Rules`.
3. **Recipients never come from text.** A `SEND_EMAIL` that came from content maps to `NEW_EXTERNAL`, which always needs approval. Only an adult's own command can map to `INTERNAL`, and it must carry `ADULT_INSTRUCTION` provenance. No address is read from a candidate action, a description or a source excerpt.
4. **Provenance is copied, never upgraded.** A candidate from forwarded mail is `EXTERNAL_CONTENT`. The planner cannot turn it into `ADULT_INSTRUCTION`.
5. **Unmapped types are dropped.** Any type with no table entry, including all financial types, yields no `ProposedAction`. It is logged and counted as a rejection, with the same visibility as a parser rejection (ADR 0017).
6. **The model never receives the planner's input.** Descriptions and excerpts stay `UntrustedText` for display only. The planner does not put them in any prompt.

## Consequences

- **The planner can only do what the table allows.** Each new kind of request is a table change and a test, not a model change. That is deliberate: it keeps the set of possible actions visible in one file.
- **A test covers every `ActionType`.** Each type must either have a table entry or be listed as explicitly unmapped. A new enum value with neither fails the build, so a type cannot be forgotten.
- **Injected text cannot pick a recipient.** The worst a manipulated candidate can do is request an action that the table already sends to approval.
- **The planner adds no latency or cost** and no model risk, and it can be tested exhaustively.
- **The review's concern about untrusted titles reaching a planner prompt does not apply**, because the planner has no prompt.
- **Rejected alternative: a model planner that works on references.** It can express more, but it adds a privileged model call, needs its own eval and an exact reference scheme, and would still need code to check its output. It is revisited only if the table cannot express a real request.
- **Rejected alternative: a model planner that sees the text.** That is the case the injection suite exists to stop.

## Table decisions (Milestone 8 work)

- **Recipient classes follow the payload.** A type maps to the widest recipient class its payload can reach. Payloads for events, tasks and drafts have no address or attendee field, so they map to `NONE`. Only `SEND_EMAIL` reaches outside the family.
- **`SEND_EMAIL` from an adult's command maps to `INTERNAL`,** as this record says. The planner reads no address, so the outbox must still refuse any send whose recipient is not one of the two adults. That check is a precondition for wiring sends (milestone 8), and it is not built yet.
- **Sensitivity is fixed per type.** Only the profile is `SENSITIVE`. Content-based sensitivity needs a deterministic check that does not exist yet. The sensitive-message rule can fire only for outside recipients, and those already need approval.
- **Financial and signing types are unmapped:** payments, purchases, transfers, financial terms and signing are dropped with a reason, and a dropped action is counted as a rejection.
- **The table is `planner-v1`.** A test requires every `ActionType` to be mapped or explicitly unmapped, so a new enum value fails the build until it is decided.
