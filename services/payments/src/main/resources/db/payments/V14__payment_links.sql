-- Payment links (ADR 0023): a merchant's request for one payment, paid on a public page by Pix or card.
-- EXPIRED is derived from expires_at when reading, like an expired Pix charge; only OPEN and PAID are stored.
CREATE TABLE payment_link (
    id           UUID PRIMARY KEY,
    merchant_id  UUID        NOT NULL REFERENCES merchant (id),
    amount_minor BIGINT      NOT NULL CHECK (amount_minor > 0),
    currency     CHAR(3)     NOT NULL,
    description  TEXT        NOT NULL,
    expires_at   TIMESTAMPTZ,
    status       TEXT        NOT NULL CHECK (status IN ('OPEN', 'PAID')),
    payment_id   UUID REFERENCES payment (id),
    paid_at      TIMESTAMPTZ,
    created_at   TIMESTAMPTZ NOT NULL,
    CHECK ((status = 'PAID') = (payment_id IS NOT NULL AND paid_at IS NOT NULL))
);

CREATE INDEX payment_link_merchant_created ON payment_link (merchant_id, created_at DESC, id DESC);

-- The link a payment was made for, if any. A link has at most one open Pix charge and any number of
-- declined card attempts; exactly one of its payments pays it.
ALTER TABLE payment ADD COLUMN payment_link_id UUID REFERENCES payment_link (id);

CREATE INDEX payment_link_payments ON payment (payment_link_id) WHERE payment_link_id IS NOT NULL;
