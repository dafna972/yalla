# Architecture

Yalla is a **modular monolith**: one deployable Spring Boot app, split into packages with narrow interfaces between them, backed by one Postgres database. At family scale, separate services would add operational cost without any benefit.

## Interface

Yalla has its own Gmail mailbox and a shared Family calendar. The adults email Yalla (or forward mail to it), and Yalla replies by email and writes to the shared calendar. Approvals are email replies in the request's thread.

## Flow

The target pipeline (Stage 1 milestones fill it in step by step). Dashed boxes are planned:

```mermaid
flowchart LR
    Adults([Adults]) -->|email| Gmail[(Yalla's Gmail)]
    Gmail --> Channel["Channels<br/>sender check"]
    Channel --> Extract["Extraction"]
    Extract --> Policy["Permission engine"]
    Policy -->|approval needed| Approval["Approval flow"]:::planned
    Policy -->|autonomous| Outbox
    Approval --> Outbox["Outbox<br/>exactly-once sends"]
    Outbox --> Gmail
    Outbox --> Cal[(Family calendar)]
    Queue["Job queue<br/>retries, dead jobs"] -.runs.-> Outbox
    Queue -.- PG[(Postgres)]
    Outbox -.- PG
    classDef planned stroke-dasharray: 5 5
```

| Stage | Package | Status |
| --- | --- | --- |
| Ingest and sender authentication | `channel` | Built, against simulators |
| Extraction (schema-validated, no tools) | `extract` | Built, against a fake model |
| Permission engine | `policy` | Built |
| Approval lifecycle | not yet | Planned |
| Side-effect execution | `outbox` | Built |
| Background work and retries | `queue` | Built |

## Roadmap

Stage 1 is a local proof of concept against simulators. Stage 2 moves to a minimal AWS setup only after Stage 1's gates pass. The interface trial runs alongside the milestones: it needs a test Google account, not Yalla's code.

```mermaid
flowchart TB
    subgraph S1["Stage 1: local proof of concept (Docker Compose, simulators, synthetic data)"]
        direction LR
        M1["1. Skeleton<br/>Spring Boot, Postgres, CI"]:::done
        M2["2. Job queue and outbox<br/>crash recovery"]:::done
        M3["3. Gmail and Calendar channels<br/>sender check, simulators"]:::done
        M4["4. Extraction and<br/>permission engine"]:::done
        M5["5. Prompt-injection<br/>test suite"]:::done
        M6["6. Approval lifecycle<br/>emergency stop"]:::done
        M7["7. Hebrew eval harness<br/>CI regression gate"]:::done
        M8["8. End-to-end demo"]:::next
        M1 --> M2 --> M3 --> M4 --> M5 --> M6 --> M7 --> M8
    end
    Trial["Interface trial, in parallel<br/>test Google account and test calendar<br/>one week of daily use, forwarding, notifications"]:::next
    Trial --> Gates
    S1 --> Gates{"Stage 1 gates<br/>dates ≥ 95% correct<br/>zero duplicate side effects<br/>zero successful injections<br/>LLM cost within budget<br/>interface trial passes"}
    Gates --> S2["Stage 2: minimal cloud<br/>Fargate, RDS, S3, Secrets Manager, KMS<br/>real Gmail and Calendar"]:::planned
    classDef done fill:#d4edda,stroke:#2e7d32
    classDef next fill:#fff3cd,stroke:#b8860b
    classDef planned stroke-dasharray: 5 5
```

Green: done. Yellow: next. Dashed: planned.

## Job queue (`queue`)

Jobs live in the `job` table and are claimed with `FOR UPDATE SKIP LOCKED`. A claim is a **lease** (`locked_until`), so a crashed worker's job is picked up again once the lease expires. The attempt number works as a **fencing token**: only the current attempt can complete or fail the job.

```
QUEUED ──claim──► RUNNING ──complete──► DONE
   ▲                 │
   └──fail (attempts left, after backoff)
                     │
                     └──fail on last attempt, or lease expired on last attempt──► DEAD
```

## Outbox (`outbox`)

Every external side effect is an `outbox_action` row. `DISPATCHING` is committed **before** the provider call, so a crash mid-call leaves a trace. Every action has a stable idempotency key (`yalla-action-<id>`) that recovery uses to ask the provider whether the action already happened.

```
APPROVED ──► DISPATCHING ──provider OK──────► SENT
   ▲              │      ──provider refused─► FAILED
   │              └──timeout, crash, stale──► UNKNOWN
   │                                            │
   └───── recovery: provider says not found ────┤
                     provider says found ───────► SENT
                     provider can't tell ───────► stays UNKNOWN (an adult decides)
```

The queue gives at-least-once execution; the outbox makes each side effect happen at most once. Together, a side effect happens once.

## Channels (`channel`)

`InboundMessage` is channel-neutral, so nothing after ingest depends on Gmail's format. `GmailApi` and `CalendarApi` are the only calls to Google. Simulators implement them in Stage 1, and real clients replace them in Stage 2. Inbound mail is accepted only from allowlisted senders with an aligned DKIM pass. Rejected mail is logged and never reaches the LLM.

## Quarantined extraction (`extract`)

`QuarantinedReader` sends a message's subject and text to the model as quoted, untrusted data, through `ExtractionModel`: text in, text out, with no way to pass tools. The day the message was received, in `Asia/Jerusalem`, goes with it as trusted instructions, outside the quoted block, so relative dates can be resolved. `ExtractionParser` accepts only output that matches the schema (facts, events, tasks, candidate actions), with length and count limits, and every item must quote the message word for word. One error rejects the whole output. Free text stays `UntrustedText`, and provenance is set by code to external content, never by the model. A candidate action is only a suggestion: the permission engine decides.

Every event date and task due date comes with the words it was resolved from (`dateText`, `dueDateText`), which must quote the message. A resolved date must fall within 30 days before or 366 days after the receive day, or the output is rejected. This checks that a date is plausible, not that it is right ([ADR 0014](decisions/0014-date-resolution-against-receive-day.md)).

The Hebrew eval has two tiers. A public synthetic set of 100 items is replayed in CI from recorded model outputs, which are keyed by prompt version, model ID and input. A private real-item set is measured locally. Every score is printed with its 95% interval, and the gate uses the point estimate ([ADR 0015](decisions/0015-eval-tiers-and-recorded-replay.md)).

## Permission engine (`policy`)

`PermissionEngine.decide(ProposedAction)` returns `AUTONOMOUS`, `APPROVAL` or `PROHIBITED` from five attributes: action type, recipient class, sensitivity, provenance and reversibility. Financial actions are prohibited in code. The rest are decided by an ordered, versioned rule list (`V1Rules`), and anything no rule covers needs approval.

## Decisions

The reasoning behind each choice is in [`decisions/`](decisions/README.md).
