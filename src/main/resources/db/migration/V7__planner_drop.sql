-- Every candidate action the planner dropped, or that no channel can carry yet (ADR 0028).
-- Counted with the rejections, so a drop is visible the way a parser rejection is (ADR 0017).
-- Holds the channel's message ID, the action type and a reason: never the message text.
create table planner_drop (
    id           bigint generated always as identity primary key,
    created_at   timestamptz not null,
    message_id   text        not null,
    action_type  text        not null,
    reason       text        not null
);

create index planner_drop_created_idx on planner_drop (created_at);
