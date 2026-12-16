-- Approval lifecycle (spec §7, §12). Approval and cancel-window states join the outbox
-- state machine, so one table still holds every side effect from request to terminal state.

alter table outbox_action drop constraint outbox_action_status_check;
alter table outbox_action add constraint outbox_action_status_check check (status in (
    'AWAITING_APPROVAL', 'REJECTED', 'EXPIRED',
    'CANCEL_WINDOW', 'CANCELLED',
    'APPROVED', 'DISPATCHING', 'SENT', 'FAILED', 'UNKNOWN'));

alter table outbox_action
    add column external            boolean     not null default false,  -- leaves the family: gets a cancel window
    add column payload_hash        text,                                  -- hash of the payload as requested
    add column approved_hash       text,                                  -- the hash that was approved
    add column thread_id           text,                                  -- the thread of the current request
    add column request_no          int         not null default 0,        -- bumps on every edit
    add column approval_expires_at timestamptz,
    add column approved_at         timestamptz,
    add column cancel_window_until timestamptz,
    add column decided_by          text;

create index outbox_thread_idx on outbox_action (thread_id);

-- The emergency stop: one row, a global pause flag (spec §7).
create table family_control (
    id         int primary key check (id = 1),
    paused     boolean     not null default false,
    changed_by text,
    changed_at timestamptz
);
insert into family_control (id) values (1);
