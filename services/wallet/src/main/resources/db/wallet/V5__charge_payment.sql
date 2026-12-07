-- A holder paying a merchant's Pix charge through payments' wallet rail (ADR 0019). Payments moves the
-- money; this row carries the holder's Idempotency-Key, the lease of the caller talking to payments,
-- and the ledger entry that names the line in the holder's statement.
CREATE TABLE pix_charge_payment (
    id              UUID PRIMARY KEY,
    holder_id       UUID        NOT NULL REFERENCES holder (id),
    idempotency_key TEXT        NOT NULL,
    request_hash    TEXT        NOT NULL,
    txid            TEXT        NOT NULL,
    payment_id      UUID        NOT NULL,
    merchant_name   TEXT        NOT NULL,
    amount_minor    BIGINT      NOT NULL CHECK (amount_minor > 0),
    status          TEXT        NOT NULL CHECK (status IN ('PENDING', 'COMPLETED', 'FAILED')),
    failure_reason  TEXT,
    ledger_entry_id UUID UNIQUE,
    lease_until     TIMESTAMPTZ,
    created_at      TIMESTAMPTZ NOT NULL,
    completed_at    TIMESTAMPTZ
);

-- A FAILED payment (insufficient balance, expired charge) releases its key, so the same key can be retried.
CREATE UNIQUE INDEX pix_charge_payment_idempotency ON pix_charge_payment (holder_id, idempotency_key) WHERE status <> 'FAILED';
CREATE INDEX pix_charge_payment_pending ON pix_charge_payment (created_at) WHERE status = 'PENDING';
