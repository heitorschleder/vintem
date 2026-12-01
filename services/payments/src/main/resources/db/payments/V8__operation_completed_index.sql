-- GET /payments/summary sums the operations that succeeded in a time window. Without this index it
-- read every payment the merchant ever had and filtered their operations by completed_at.
CREATE INDEX payment_operation_succeeded_completed ON payment_operation (completed_at) WHERE status = 'SUCCEEDED';
