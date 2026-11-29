CREATE TABLE account (
    id             UUID PRIMARY KEY,
    code           TEXT        NOT NULL UNIQUE,
    name           TEXT        NOT NULL,
    type           TEXT        NOT NULL CHECK (type IN ('ASSET', 'LIABILITY', 'EQUITY', 'REVENUE', 'EXPENSE')),
    currency       CHAR(3)     NOT NULL,
    allow_negative BOOLEAN     NOT NULL DEFAULT false,
    balance_minor  BIGINT      NOT NULL DEFAULT 0,
    created_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    -- Last line of defence: the service checks this first and returns a clear error.
    CONSTRAINT account_balance_not_negative CHECK (allow_negative OR balance_minor >= 0)
);

CREATE TABLE journal_entry (
    id              UUID PRIMARY KEY,
    idempotency_key TEXT        NOT NULL UNIQUE,
    request_hash    TEXT        NOT NULL,
    description     TEXT        NOT NULL,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE posting (
    seq                 BIGSERIAL PRIMARY KEY,
    entry_id            UUID    NOT NULL REFERENCES journal_entry (id),
    account_id          UUID    NOT NULL REFERENCES account (id),
    direction           TEXT    NOT NULL CHECK (direction IN ('DEBIT', 'CREDIT')),
    amount_minor        BIGINT  NOT NULL CHECK (amount_minor > 0),
    currency            CHAR(3) NOT NULL,
    balance_after_minor BIGINT  NOT NULL
);

CREATE INDEX posting_account_seq ON posting (account_id, seq DESC);
CREATE INDEX posting_entry ON posting (entry_id);
