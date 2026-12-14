# 0007. Google behind small interfaces, tested with simulators

Status: Accepted (Milestone 3)

## Context

Yalla's interface is its own Gmail mailbox and a shared calendar. Stage 1 must be fully testable without a Google account, and later chat channels must not force changes to the pipeline.

## Decision

- `InboundMessage` is channel-neutral: sender, thread, text, attachments and the provider's message ID.
- `GmailApi` and `CalendarApi` are the only calls Yalla makes to Google. Parsing, sender checks, idempotency and reconciliation sit above them and are the same code in tests and production.
- In-memory simulators (`GmailSimulator`, `CalendarSimulator`) keep the provider rules Yalla relies on: a history cursor, Sent searchable by `Message-ID`, replies joining their thread, and Calendar rejecting duplicate or invalid event IDs. They are used instead of Mockito mocks.
- Fixtures in `src/test/resources/fixtures/gmail/` use Gmail's real JSON format, with synthetic content.
- **Idempotency per provider:** Gmail has no idempotency key, so the action key becomes the email's `Message-ID`, and recovery searches Sent for it. Calendar lets the client choose the event ID, so the key is base32hex-encoded into a valid ID, and "already exists" counts as success.
- Text parts are decoded with each part's declared charset (Hebrew mail can be `windows-1255`).

## Consequences

- Tests check outcomes ("one email in Sent"), not method calls.
- Stage 2 swaps only the thin clients.
- Open risk: Gmail may not keep a custom `Message-ID`. This must be checked against real Gmail before Stage 2.
