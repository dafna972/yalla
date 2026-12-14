# Yalla

[![CI](https://github.com/dafna972/yalla/actions/workflows/ci.yml/badge.svg)](https://github.com/dafna972/yalla/actions/workflows/ci.yml)

A family AI assistant, built as a modular monolith with Java 21, Spring Boot, and Postgres. This is the Stage 1 local proof of concept: everything runs on Docker Compose against simulated integrations and synthetic data only.

## Run it

Requires Docker.

```sh
docker compose up --build
curl http://localhost:8080/actuator/health
```

When the app and Postgres are both up, the health endpoint returns `"status":"UP"`, and its `db` component is `UP` too.

## Build and test

Requires JDK 21 and Docker. The tests start a real Postgres with Testcontainers.

```sh
./mvnw verify
```

## CI

GitHub Actions (`.github/workflows/ci.yml`) runs on every push and pull request:

- **Build and test:** `./mvnw verify`
- **Docker Compose smoke test:** brings up the full stack, waits for both health checks, and confirms that the health endpoint reports the database as UP

## Docs

- [`docs/architecture.md`](docs/architecture.md): modules, data flow and state machines
- [`docs/decisions/`](docs/decisions/README.md): one record per design decision
- [`CLAUDE.md`](CLAUDE.md): code map, commands and conventions for contributors and coding agents
