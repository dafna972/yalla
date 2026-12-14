-- Postgres-backed job queue. Workers claim jobs with FOR UPDATE SKIP LOCKED;
-- a claim is a lease, so a job whose worker crashed can be claimed again.
create table job (
    id           bigint generated always as identity primary key,
    type         text        not null,
    payload      jsonb       not null,
    status       text        not null default 'QUEUED'
                             check (status in ('QUEUED', 'RUNNING', 'DONE')),
    attempts     int         not null default 0,
    run_at       timestamptz not null default now(),
    locked_until timestamptz,
    created_at   timestamptz not null default now()
);

-- Covers the claim query; DONE jobs pile up over time and are left out of the index.
create index job_claimable_idx on job (run_at) where status in ('QUEUED', 'RUNNING');
