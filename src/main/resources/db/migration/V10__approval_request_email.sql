-- An approval request's email to the adults (ADR 0034). Set on the email row, pointing at the request it asks about.
-- When the email is sent, the request's thread is bound to the thread the email landed in.
alter table outbox_action add column request_for bigint references outbox_action (id);
