# 0009. A deterministic permission engine decides every action

Status: Accepted (Milestone 4)

## Context

An LLM proposes actions from content that may be adversarial. Whether an action runs on its own, waits for an adult, or never runs must not depend on the model.

## Decision

- `PermissionEngine.decide(ProposedAction)` is plain code with no LLM. It returns `AUTONOMOUS`, `APPROVAL` or `PROHIBITED`.
- An action is described by five attributes: action type, recipient class, sensitivity, provenance and reversibility.
- Financial actions (payment, purchase, transfer, agreeing to financial terms, signing) are prohibited in code, before any rule is read. A `Rule` can't return `PROHIBITED`.
- The rest is an ordered, versioned `RuleSet` (`V1Rules`). The first match wins, so stricter rules come first, and anything no rule covers needs approval.
- Every `Decision` names its rule ID and rules version for the audit trail.

## Consequences

- No rule or setting can unlock a prohibited action.
- Defaults are safe: an unforeseen combination waits for an adult.
- Tests cover every row of the V1 table, check that every rule is reachable, and check invariants over all attribute combinations, such as "nothing reaches anyone outside the family without approval".
