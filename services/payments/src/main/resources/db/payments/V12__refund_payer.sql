-- A refund of a charge paid from a Vintém wallet credits that wallet back (ADR 0020). The refund carries
-- the settlement's payer_account_id but no payer_reference: the reference names one payment attempt,
-- and the wallet rail resumes or replays settlements by it.
ALTER TABLE payment_operation DROP CONSTRAINT payment_operation_payer;
ALTER TABLE payment_operation DROP CONSTRAINT payment_operation_payer_settlement;
ALTER TABLE payment_operation ADD CONSTRAINT payment_operation_payer CHECK (
    CASE type
        WHEN 'PIX_SETTLEMENT' THEN (payer_account_id IS NULL) = (payer_reference IS NULL)
        WHEN 'REFUND' THEN payer_reference IS NULL
        ELSE payer_account_id IS NULL AND payer_reference IS NULL
    END);
