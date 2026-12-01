-- The retention job (ADR 0017) deletes finished idempotency records by completion time and published outbox
-- rows by publish time.
--
-- Retention counts from completion, not from the claim: an operation can stay pending for as long as the
-- ledger is down, and its key must still replay for a full day after it finishes. Records finished before
-- this column existed get their claim time, which was all there was.
ALTER TABLE idempotency_record ADD COLUMN completed_at TIMESTAMPTZ;
UPDATE idempotency_record SET completed_at = created_at WHERE status = 'DONE';

-- Plain CREATE INDEX blocks writes to both tables while it builds. Compose runs one payments instance and
-- the tables are small outside load tests; a large production table would use CREATE INDEX CONCURRENTLY
-- in a migration that runs outside a transaction.
CREATE INDEX idempotency_record_done_completed ON idempotency_record (completed_at) WHERE status = 'DONE';
CREATE INDEX outbox_message_published ON outbox_message (published_at) WHERE published_at IS NOT NULL;
