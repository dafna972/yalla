# Yalla: guide for contributors and coding agents

Yalla is a family AI assistant built as a modular monolith (Java 21, Spring Boot, Postgres). This repo is the Stage 1 local proof of concept: it runs on Docker Compose against simulated integrations only.

**This repo is public.** Everything committed here, including history, commit messages and CI logs, is visible to anyone.

## Hard rules

- **Synthetic data only.** Test data, fixtures and examples use invented names and placeholder values (`050-000-0000`, `parent@example.com`). Never commit real messages, emails, names, documents or recorded payloads.
- **No secrets.** The only credentials in the repo are the local Compose defaults (`yalla`/`yalla`). No `.env` files, API keys, OAuth secrets or cloud account IDs.
- **Migrations are immutable.** Never edit a file in `src/main/resources/db/migration/` that has been committed. Add a new `V<n>__<what>.sql` instead ([ADR 0002](docs/decisions/0002-flyway-migrations.md)).
- **Never hold a database transaction open across a network call.** External side effects go through the outbox ([ADR 0004](docs/decisions/0004-outbox-for-side-effects.md)).
- **Only the permission engine decides whether an action runs.** An LLM may propose an action, but it never decides ([ADR 0009](docs/decisions/0009-deterministic-permission-engine.md)).

## Commands

```sh
./mvnw verify                       # build and run every test (needs Docker: tests use Testcontainers)
./mvnw test -Dtest=JobQueueTest     # run one test class
docker compose up --build           # run the app and Postgres locally
curl http://localhost:8080/actuator/health
```

## Code map

All code is under `src/main/java/yalla/`, one package per module. Each package has a matching test package.

| Package | What it does | Key types |
| --- | --- | --- |
| `queue` | Postgres job queue: leased claims, retries with backoff, dead jobs | `JobQueue`, `Job`, `Backoff`, `QueueConfig` |
| `outbox` | Runs every external side effect exactly once, with crash recovery | `OutboxStore`, `Dispatcher`, `Channel`, `OutboxAction` |
| `channel` | Gmail and Calendar adapters, sender authentication, simulators | `InboundMessage`, `gmail/GmailChannel`, `gmail/SenderCheck`, `calendar/CalendarChannel` |
| `extract` | Quarantined reader: the model reads untrusted content with no tools, and only schema-valid output is used | `QuarantinedReader`, `ExtractionParser`, `Extraction`, `UntrustedText` |
| `policy` | Deterministic permission engine: autonomous, approval or prohibited | `PermissionEngine`, `V1Rules`, `Rule`, `ProposedAction` |
| `approval` | Approval lifecycle: requests, replies bound to a thread, cancel window, expiry, emergency stop | `ApprovalService`, `ApprovalStore`, `Commands` |

Other places:

- `src/main/resources/db/migration/`: Flyway SQL migrations, applied in order on startup.
- `src/test/resources/fixtures/`: synthetic provider payloads (Gmail JSON) used by the channel tests.
- `src/test/resources/eval/`: the labelled Hebrew eval set (synthetic), scored by `HebrewEvalTest` as a CI gate.
- `docs/architecture.md`: how the modules fit together and the state machines.
- `docs/decisions/`: one short record per design decision (ADR), numbered.

## Conventions

- **Tests run against real Postgres** through Testcontainers, not H2 or mocks ([ADR 0003](docs/decisions/0003-real-postgres-in-tests.md)).
- **External providers sit behind small interfaces** (`GmailApi`, `CalendarApi`) with in-memory simulators that keep the provider's rules ([ADR 0007](docs/decisions/0007-provider-interfaces-and-simulators.md)).
- **State changes are conditional updates** (`update ... where status = ? and attempts = ?`), so the database decides races, even across instances.
- **Inject what varies** (randomness, time when it matters) so tests are deterministic.
- **Test names are sentences** that state the guaranteed behavior, such as `concurrentDispatchersSendOnlyOnce`.
- **Small, finished slices:** each milestone lands as one or more commits that build and pass CI on their own.

## When you make a design decision

Add a record to `docs/decisions/` using the next number and the format of the existing ones (Context, Decision, Consequences), and link it from `docs/decisions/README.md`. If it changes how modules connect, update `docs/architecture.md` too.
