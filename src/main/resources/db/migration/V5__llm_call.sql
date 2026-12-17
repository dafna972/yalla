-- Lineage for every model call (ADR 0021). Hashes, sizes, timing and parser error messages only:
-- never the message, the model's output or the prompt text. Token counts stay empty until a
-- provider reports usage.
create table llm_call (
    id              bigint generated always as identity primary key,
    created_at      timestamptz not null default now(),
    message_id      text        not null,                 -- the channel's message ID, a reference
    attempt         int         not null check (attempt in (1, 2)),
    model           text        not null,
    prompt_version  text        not null,
    input_hash      text        not null,
    output_hash     text,                                 -- null when the call failed
    input_chars     int         not null,
    output_chars    int,
    input_tokens    int,
    output_tokens   int,
    latency_ms      int         not null,
    outcome         text        not null check (outcome in ('ok', 'rejected', 'error')),
    error_messages  text        not null default ''       -- cleaned parser messages, one per line
);

create index llm_call_message_idx on llm_call (message_id);
