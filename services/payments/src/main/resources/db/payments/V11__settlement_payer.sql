-- A Pix settlement paid from a Vintém wallet (ADR 0019) debits the payer's ledger account instead of the
-- Pix clearing account. payer_reference is the wallet's own id for the attempt: a retry with the same
-- reference resumes the settlement, another reference is someone else paying.
ALTER TABLE payment_operation ADD COLUMN payer_account_id UUID;
ALTER TABLE payment_operation ADD COLUMN payer_reference TEXT;
ALTER TABLE payment_operation ADD CONSTRAINT payment_operation_payer
    CHECK ((payer_account_id IS NULL) = (payer_reference IS NULL));
ALTER TABLE payment_operation ADD CONSTRAINT payment_operation_payer_settlement
    CHECK (payer_account_id IS NULL OR type = 'PIX_SETTLEMENT');
-- The journal entry the operation posted, so the wallet can name the line in the payer's statement.
ALTER TABLE payment_operation ADD COLUMN ledger_entry_id UUID;
