# Architecture

Yalla is a **modular monolith**: one deployable Spring Boot app, split into packages with narrow interfaces between them, backed by one Postgres database. At family scale, separate services would add operational cost without any benefit.

## Interface

Yalla has its own Gmail mailbox and a shared Family calendar. The adults email Yalla (or forward mail to it), and Yalla replies by email and writes to the shared calendar. Approvals are email replies in the request's thread.

## Flow

The pipeline as built against simulators. Dotted lines are background work and the shared Postgres tables.

```mermaid
flowchart LR
    Adults([Adults]) -->|email| Gmail[(Yalla's Gmail)]
    Gmail --> Channel["Channels<br/>sender check"]
    Channel --> Extract["Extraction"]
    Extract -->|candidate action| Planner["Planner<br/>fixed table, no model,<br/>no address read"]
    Planner --> Policy["Permission engine"]
    Policy -->|approval needed| Approval["Approval lifecycle<br/>thread, hash, cancel window, stop"]
    Policy -->|autonomous| Outbox
    Approval --> Outbox["Outbox<br/>exactly-once sends"]
    Outbox --> Guard{"Outbox guard<br/>every recipient is an adult?"}
    Guard -->|yes| Gmail
    Guard -->|"no: FAILED, nothing sent"| Refused[(Rejected, logged)]
    Outbox --> Cal[(Family calendar)]
    Queue["Job queue<br/>retries, dead jobs"] -.runs.-> Outbox
    Queue -.- PG[(Postgres)]
    Outbox -.- PG
```

| Stage | Package | Status |
| --- | --- | --- |
| Ingest and sender authentication | `channel` | Built, against simulators |
| Extraction (schema-validated, no tools) | `extract` | Built, against a fake model |
| Permission engine | `policy` | Built |
| Planner (deterministic table, no model) | `planner` | Built (ADR 0018). `CandidateRouter` calls it for every candidate; a drop or a type with no channel is counted (ADR 0028). Calendar events map from the message's one timed event (ADR 0029) |
| Approval lifecycle | `approval` | Built (ADR 0011). Receives planned actions from the router. The request email that asks the adults is not sent yet |
| Side-effect execution | `outbox` | Built |
| Outbox guard (every email goes to an adult) | `outbox` | Built (ADR 0027). Refuses before the provider is called |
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

Approval states live in the same table, so one row covers a side effect from request to end.

```
AWAITING_APPROVAL ──reject──────────────────► REJECTED
AWAITING_APPROVAL ──24 h, no decision──────► EXPIRED
AWAITING_APPROVAL ──approve, internal──────► APPROVED
AWAITING_APPROVAL ──approve, external──────► CANCEL_WINDOW (5 min)
CANCEL_WINDOW     ──"cancel" in window────► CANCELLED
CANCEL_WINDOW     ──window ends───────────► APPROVED

APPROVED ──► DISPATCHING ──provider OK──────► SENT
                  │      ──provider refused─► FAILED
                  └──timeout, crash, stale──► UNKNOWN
                                                  │
        recovery: provider says not found ────────┤
                  provider says found ────────────► SENT
                  provider can't tell ────────────► stays UNKNOWN (an adult decides)
```

Before the provider is called, the outbox guard (ADR 0027) checks the recipients. For email, every address must be one of the two adults, and with none configured nothing is sent. A refused action is recorded as `FAILED` and never reaches the provider.

The queue gives at-least-once execution; the outbox makes each side effect happen at most once. Together, a side effect happens once.

## Approvals (`approval`)

An action that needs an adult's decision waits in the outbox as `AWAITING_APPROVAL`. Each transition is one conditional update, so the database decides races when two adults answer at once. Each request has its own thread, and a reply counts only in that thread. The payload hash is recorded at request time and copied to `approved_hash` on approval. An edit gives the request a new thread and hash, so earlier approvals stop matching. Requests expire after 24 hours, and external sends wait 5 minutes in `CANCEL_WINDOW`.

The emergency stop is one flag in `family_control`, and the dispatcher checks it before it claims any action. Resume sends approved requests older than one hour back to `AWAITING_APPROVAL`. Commands (approve, reject, cancel, stop, resume) are matched in code before any LLM call, and only the allowlisted adults can use them.

Decision record: [ADR 0011](decisions/0011-approval-lifecycle.md).

## Channels (`channel`)

`InboundMessage` is channel-neutral, so nothing after ingest depends on Gmail's format. `GmailApi` and `CalendarApi` are the only calls to Google. Simulators implement them in Stage 1, and real clients replace them in Stage 2. Inbound mail is accepted only from allowlisted senders with an aligned DKIM pass. Rejected mail is logged and never reaches the LLM.

## Quarantined extraction (`extract`)

`QuarantinedReader` sends a message's subject and text to the model as quoted, untrusted data, through `ExtractionModel`: text in, text out, with no way to pass tools. `ExtractionParser` accepts only output that matches the schema (facts, events, tasks, candidate actions), with length and count limits, and every item must quote the message word for word. One error rejects the whole output. Free text stays `UntrustedText`, and provenance is set by code to external content, never by the model. A candidate action is only a suggestion: the permission engine decides. The Claude adapter constrains the output to the extraction schema and stops calling after repeated failures (ADR 0030).

## Permission engine (`policy`)

`PermissionEngine.decide(ProposedAction)` returns `AUTONOMOUS`, `APPROVAL` or `PROHIBITED` from five attributes: action type, recipient class, sensitivity, provenance and reversibility. Financial actions are prohibited in code. The rest are decided by an ordered, versioned rule list (`V1Rules`), and anything no rule covers needs approval.

## Decisions

The reasoning behind each choice is in [`decisions/`](decisions/README.md).
