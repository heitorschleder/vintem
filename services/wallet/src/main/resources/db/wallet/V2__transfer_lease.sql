-- Only the caller holding an unexpired lease posts a PENDING transfer to the ledger, so a transfer that
-- failed on an insufficient balance can never be posted later by a concurrent retry of the same key.
ALTER TABLE pix_transfer ADD COLUMN lease_until TIMESTAMPTZ;
-- Why a FAILED transfer failed: insufficient-balance or ledger-rejected.
ALTER TABLE pix_transfer ADD COLUMN failure_reason TEXT;
