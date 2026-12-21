# 0036. Stage 2 runs the Compose stack on one small server, and the managed AWS design is kept for when it is needed

Status: Proposed (Stage 2). Not accepted until a provider is compared on current prices.

## Context

Spec §11 plans Stage 2 as a minimal AWS stack: one Fargate service, RDS Postgres (single-AZ), S3 for temporary media, Secrets Manager, one KMS key and CloudWatch. Spec §14 estimates the whole system at roughly $55–115 a month. Of that, hosting is about $35–60, and it is fixed: it is paid before a single mail is read. The LLM is the variable part, and it is capped in code (ADR 0022).

The workload is small and predictable:

- Two adults, one mailbox, mail measured in messages a day, not per second.
- Yalla polls Gmail and Calendar. Nothing calls in, so it needs no load balancer, API Gateway or public HTTPS endpoint.
- It is already one deployable unit: the app and Postgres in Docker Compose (ADR 0001), with the queue and outbox in Postgres (ADRs 0004, 0005). Recovery after a crash is designed in, so a restart loses no work.

What the managed stack buys is mostly operations: patching, automated snapshots, key management with an audit trail, and a restart on failure. At this scale those can be covered more cheaply, at the cost of the owner doing some of the work.

## Decision

1. **Stage 2 runs the Stage 1 Compose stack on one small virtual server.** The image and the Compose file are the same, so moving needs no code change. The provider is chosen by a written comparison of current prices, region (EU or Israel), included IPv4 and disk snapshots. No price is assumed here.
2. **No inbound ports are open to the internet.** Yalla only makes outbound calls. Administration goes through SSH, by key only. The admin page is reached through an SSH tunnel until a separate decision gives it a public entry point.
3. **Backups go to Yalla's own Google Drive.** A nightly `pg_dump` is encrypted on the server, then uploaded with the `drive.file` scope, so Yalla can see only the files it created. Dumps are kept for 30 days. A restore to a fresh server is tested once before go-live and after any change to the backup job.
4. **Secrets are sealed in the app with one master key, not in KMS and Secrets Manager.** OAuth refresh tokens and other sensitive fields are encrypted with AES-GCM. The associated data names the row and its purpose, so a ciphertext cannot be moved to another row. The master key lives in a root-only file on the server, outside the image and the repo, and the app reads it at startup.
5. **Temporary media stays on local disk** and is deleted after one day by a scheduled job, which replaces the S3 lifecycle rule.
6. **Monitoring is a heartbeat, not CloudWatch.** The app sends an outbound heartbeat to an external uptime check, which alerts the adults when it stops. Alerts that the app can raise itself (dead jobs, `invalid_grant`, spend at 70%) go to the adults by email, inside the outbox guard (ADR 0027).
7. **The managed AWS design stays documented as the next step.** Yalla moves to it if any of these happen: it serves more than one household, downtime of a few hours becomes a real cost, or the time spent on the server outgrows the money saved.

## Consequences

- **The fixed monthly cost drops to one small server plus Drive storage**, which is measured once a provider is chosen. The LLM spend guard (ADR 0022) is unchanged.
- **The owner runs the server.** OS security updates are automatic, but reboots, disk space and the backup job are the owner's to watch. The heartbeat catches a dead app, not a full disk, so the app also reports free disk space in its health check.
- **There is one point of failure.** A dead server stops Yalla until it is rebuilt from the image and the last dump. The outbox and the queue make that safe: nothing is sent twice and nothing is lost after the last backup (ADR 0004). Up to a day of state can be lost, which is acceptable for family admin.
- **The master key is weaker than KMS.** Anyone with root on the server can read the key and decrypt every secret. With KMS, the key itself never leaves AWS and every use is logged. On a single-tenant server with no inbound ports, root access already means the attacker has the running app, so the gain from KMS is mainly the audit trail.
- **Yalla's Google account gains the `drive.file` scope.** This scope is narrow, but it is another permission to review at consent time.
- **The managed design is not thrown away.** Spec §11 still describes it, and this record says when to move to it.
- **Rejected alternative: the spec's Fargate and RDS stack.** It costs more each month than the expected LLM spend, mostly for operations that a two-adult workload does not need yet.
- **Rejected alternative: Fargate with a cheaper managed Postgres.** This saves on the database but keeps the always-on compute and the AWS fixed items, and it adds a second provider.
- **Rejected alternative: serverless functions.** Yalla is a Spring Boot app with a polling loop and a queue worker. Splitting it into functions would be a rewrite, and JVM cold starts would add latency to every run.

Related: [ADR 0001](0001-container-build-and-ci.md), [ADR 0004](0004-outbox-for-side-effects.md), [ADR 0005](0005-postgres-job-queue-with-leases.md), [ADR 0022](0022-llm-cost-and-call-limits.md), [ADR 0027](0027-outbox-guard-recipients-are-the-adults.md).
