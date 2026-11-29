CREATE TABLE holder (
    id                UUID PRIMARY KEY,
    name              TEXT        NOT NULL,
    -- CPF digits only.
    document          CHAR(11)    NOT NULL UNIQUE,
    ledger_account_id UUID        NOT NULL UNIQUE,
    password_hash     TEXT        NOT NULL,
    failed_sign_ins   INT         NOT NULL DEFAULT 0,
    locked_until      TIMESTAMPTZ,
    created_at        TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- Opaque bearer tokens; only their SHA-256 is stored.
CREATE TABLE session (
    id         UUID PRIMARY KEY,
    holder_id  UUID        NOT NULL REFERENCES holder (id),
    token_hash TEXT        NOT NULL UNIQUE,
    expires_at TIMESTAMPTZ NOT NULL,
    created_at TIMESTAMPTZ NOT NULL
);

CREATE INDEX session_holder ON session (holder_id);

CREATE TABLE pix_key (
    key        TEXT PRIMARY KEY,
    type       TEXT        NOT NULL CHECK (type IN ('CPF', 'EMAIL', 'PHONE', 'RANDOM')),
    holder_id  UUID        NOT NULL REFERENCES holder (id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX pix_key_holder ON pix_key (holder_id);

CREATE TABLE pix_transfer (
    id                  UUID PRIMARY KEY,
    holder_id           UUID        NOT NULL REFERENCES holder (id),
    idempotency_key     TEXT        NOT NULL,
    request_hash        TEXT        NOT NULL,
    recipient_holder_id UUID        NOT NULL REFERENCES holder (id),
    recipient_key       TEXT        NOT NULL,
    amount_minor        BIGINT      NOT NULL CHECK (amount_minor > 0),
    description         TEXT,
    status              TEXT        NOT NULL CHECK (status IN ('PENDING', 'COMPLETED', 'FAILED')),
    ledger_entry_id     UUID UNIQUE,
    created_at          TIMESTAMPTZ NOT NULL,
    completed_at        TIMESTAMPTZ
);

-- A FAILED transfer (insufficient balance) releases its key, so the same key can be retried.
CREATE UNIQUE INDEX pix_transfer_idempotency ON pix_transfer (holder_id, idempotency_key) WHERE status <> 'FAILED';
CREATE INDEX pix_transfer_pending ON pix_transfer (status, created_at) WHERE status = 'PENDING';
