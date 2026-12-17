-- When the current version of an approval request was asked for, on the application clock (ADR 0026).
-- Set with the same clock as approved_at, so time to approve is not mixed across two clocks.
-- created_at uses the database clock and is not used for approval timing.
alter table outbox_action add column requested_at timestamptz;
