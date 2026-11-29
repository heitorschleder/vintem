-- A merchant is a tenant of the payments API. Its money lives in one ledger account.
CREATE TABLE merchant (
    id                UUID PRIMARY KEY,
    name              TEXT        NOT NULL,
    ledger_account_id UUID        NOT NULL UNIQUE,
    created_at        TIMESTAMPTZ NOT NULL
);

-- Only the SHA-256 of a key is stored; the key itself is shown once, when it is created.
CREATE TABLE api_key (
    id           UUID PRIMARY KEY,
    merchant_id  UUID        NOT NULL REFERENCES merchant (id),
    label        TEXT        NOT NULL,
    secret_hash  TEXT        NOT NULL UNIQUE,
    hint         CHAR(4)     NOT NULL,
    created_at   TIMESTAMPTZ NOT NULL,
    last_used_at TIMESTAMPTZ,
    revoked_at   TIMESTAMPTZ
);

CREATE INDEX api_key_merchant ON api_key (merchant_id);
