# 0003. Tests run against real Postgres with Testcontainers

Status: Accepted (Milestone 1)

## Context

The queue and the outbox depend on Postgres-specific behavior: row locks, `FOR UPDATE SKIP LOCKED`, conditional updates under concurrency, and partial indexes. An in-memory database or a mock can't reproduce it.

## Decision

Tests that touch the database start a disposable Postgres 17 container with Testcontainers. `@ServiceConnection` points Spring at it.

## Consequences

- Tests catch SQL errors, constraint violations and locking bugs, not just whether a method was called.
- Running the tests requires Docker.
- Tests never receive real connection details, so they can't touch real data.
