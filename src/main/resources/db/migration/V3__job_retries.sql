-- Retries: a failed job is queued again after a backoff, until it reaches its
-- job type's maximum attempt count. Then it becomes DEAD and stays visible for
-- an adult to look at, instead of being retried forever or silently dropped.
-- V1 is never edited once applied; schema changes are new migrations.
alter table job drop constraint job_status_check;
alter table job add constraint job_status_check
    check (status in ('QUEUED', 'RUNNING', 'DONE', 'DEAD'));

-- The default only fills rows that existed before this migration;
-- JobQueue always sets max_attempts explicitly.
alter table job add column max_attempts int not null default 5 check (max_attempts > 0);
alter table job add column last_error text;
