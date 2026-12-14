# 0001. Multi-stage Docker build, non-root user, two CI jobs

Status: Accepted (Milestone 1)

## Context

The app must run with one command (`docker compose up`), and CI must catch both code bugs and packaging bugs.

## Decision

- **Multi-stage `Dockerfile`:** a Maven and JDK stage builds the jar, and the runtime image contains only the JRE and the jar. `pom.xml` is copied and dependencies resolved before the source is copied, so code changes reuse the cached dependency layer.
- **Non-root user:** the container runs as `yalla`. The app needs no root privileges, and it will read untrusted email and hold OAuth tokens.
- **Compose waits for health:** the app `depends_on` Postgres with `condition: service_healthy`, and the app's own health check calls `/actuator/health`, which includes the database.
- **Two CI jobs:** `build-and-test` (`./mvnw verify`) proves the code, and `compose-smoke` brings up the real image and Compose file and asserts that `db` is `UP`.

## Consequences

- The image is smaller, has less attack surface and doesn't depend on the build machine's tools.
- Each CI job catches bugs the other misses (a failing test vs. a wrong `YALLA_DB_URL`), and they run in parallel.
- Health details show only component names and statuses (`show-components: always`), not connection details.
