CREATE TABLE payment (
    id                  UUID PRIMARY KEY,
    method              TEXT        NOT NULL CHECK (method IN ('CARD', 'PIX')),
    status              TEXT        NOT NULL CHECK (status IN ('PENDING', 'PAID', 'AUTHORIZED', 'DECLINED', 'CAPTURED',
                                                               'VOIDED', 'PARTIALLY_REFUNDED', 'REFUNDED')),
    merchant_account_id UUID        NOT NULL,
    amount_minor        BIGINT      NOT NULL CHECK (amount_minor > 0),
    currency            CHAR(3)     NOT NULL,
    captured_minor      BIGINT      NOT NULL DEFAULT 0,
    refunded_minor      BIGINT      NOT NULL DEFAULT 0,
    description         TEXT        NOT NULL,
    card_last4          CHAR(4),
    decline_reason      TEXT,
    pix_txid            TEXT UNIQUE,
    pix_copy_paste      TEXT,
    pix_expires_at      TIMESTAMPTZ,
    created_at          TIMESTAMPTZ NOT NULL,
    updated_at          TIMESTAMPTZ NOT NULL,
    CONSTRAINT payment_amounts CHECK (captured_minor BETWEEN 0 AND amount_minor
                                      AND refunded_minor BETWEEN 0 AND captured_minor)
);

-- One money-moving step of a payment. Its id is the ledger idempotency key ("payments:<id>").
CREATE TABLE payment_operation (
    id             UUID PRIMARY KEY,
    payment_id     UUID        NOT NULL REFERENCES payment (id),
    type           TEXT        NOT NULL CHECK (type IN ('CAPTURE', 'PIX_SETTLEMENT', 'REFUND')),
    amount_minor   BIGINT      NOT NULL CHECK (amount_minor > 0),
    status         TEXT        NOT NULL CHECK (status IN ('PENDING', 'SUCCEEDED', 'FAILED')),
    failure_reason TEXT,
    -- Lease of the completer currently posting this operation; nobody else posts it until then.
    in_flight_until TIMESTAMPTZ,
    created_at     TIMESTAMPTZ NOT NULL,
    completed_at   TIMESTAMPTZ
);

CREATE INDEX payment_operation_payment ON payment_operation (payment_id);
CREATE INDEX payment_operation_pending ON payment_operation (created_at) WHERE status = 'PENDING';

CREATE TABLE idempotency_record (
    key             TEXT PRIMARY KEY,
    request_hash    TEXT        NOT NULL,
    status          TEXT        NOT NULL CHECK (status IN ('IN_PROGRESS', 'DONE')),
    operation_id    UUID REFERENCES payment_operation (id),
    response_status INT,
    response_body   JSONB,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE outbox_event (
    id           BIGSERIAL PRIMARY KEY,
    event_id     UUID        NOT NULL UNIQUE,
    aggregate_id UUID        NOT NULL,
    type         TEXT        NOT NULL,
    payload      JSONB       NOT NULL,
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    published_at TIMESTAMPTZ,
    attempts     INT         NOT NULL DEFAULT 0,
    last_error   TEXT
);

CREATE INDEX outbox_event_unpublished ON outbox_event (id) WHERE published_at IS NULL;
