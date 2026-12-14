# 0002. Schema changes are immutable Flyway migrations

Status: Accepted (Milestone 2)

## Context

The schema must be identical in tests, in Compose and later in production. It also needs Postgres features such as partial indexes and `check` constraints.

## Decision

Every schema change is a numbered SQL file in `src/main/resources/db/migration/` (`V1__create_job_table.sql`, ...). Flyway applies new files on startup. Hibernate never generates the schema. A committed migration is never edited: every change is a new file.

## Consequences

- Every environment runs the same SQL, in the same order.
- Flyway checksums applied files, so editing an old file fails startup on any database that already ran it. That is intended.
- Changing a constraint means dropping it by name and adding it again in a new file (see `V3__job_retries.sql`).
