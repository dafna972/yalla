-- Every external side effect goes through this table. An action is marked
-- DISPATCHING, and that is committed, before the external call. A crash mid-call
-- therefore leaves a trace, and the action is reconciled instead of resent blindly.
-- Approval states (awaiting approval, rejected, expired, cancelled) come later;
-- for now an action enters already approved.
create table outbox_action (
    id                bigint generated always as identity primary key,
    channel           text        not null,
    payload           jsonb       not null,
    status            text        not null default 'APPROVED'
                                  check (status in ('APPROVED', 'DISPATCHING', 'SENT', 'FAILED', 'UNKNOWN')),
    dispatch_attempts int         not null default 0,
    dispatching_since timestamptz,
    provider_ref      text,
    failure_reason    text,
    created_at        timestamptz not null default now()
);

-- Recovery looks for actions stuck in DISPATCHING; only those are indexed.
create index outbox_dispatching_idx on outbox_action (dispatching_since) where status = 'DISPATCHING';
