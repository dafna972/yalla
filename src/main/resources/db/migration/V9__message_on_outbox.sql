-- The channel message an outbox action came from (ADR 0033). With llm_call.message_id and planner_drop.message_id,
-- this joins one message to its model calls, its drops and the actions its candidates became.
-- Nullable: rows from before V9 do not know, and Yalla's own status replies have no source message (ADR 0031).
alter table outbox_action add column message_id text;
create index outbox_action_message_idx on outbox_action (message_id);
