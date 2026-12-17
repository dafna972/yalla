-- Where each outbox action came from (ADR 0032): the adult's own words, or external content.
-- Nullable: rows from before V8 do not know, and Yalla's own status replies have no provenance (ADR 0031).
alter table outbox_action add column provenance text
    check (provenance in ('ADULT_INSTRUCTION', 'EXTERNAL_CONTENT'));
