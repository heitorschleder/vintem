-- The retention job (ADR 0017) deletes finished idempotency records by age and published outbox rows by
-- publish time. These indexes let it find them without reading the rows it keeps.
CREATE INDEX idempotency_record_done_created ON idempotency_record (created_at) WHERE status = 'DONE';
CREATE INDEX outbox_message_published ON outbox_message (published_at) WHERE published_at IS NOT NULL;
