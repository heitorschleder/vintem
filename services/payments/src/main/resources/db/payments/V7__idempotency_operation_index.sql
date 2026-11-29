-- Finishing or releasing an operation looks its idempotency record up by operation_id. Without an
-- index that was a full scan per capture, refund and Pix settlement (found by the load test).
CREATE INDEX idempotency_record_operation_id ON idempotency_record (operation_id) WHERE operation_id IS NOT NULL;
