-- Antifraud for card payments (ADR 0008).
-- card_fingerprint is HMAC-SHA256 of the card number with a server key: it links attempts with the
-- same card without storing the number.
ALTER TABLE payment ADD COLUMN card_fingerprint TEXT;
ALTER TABLE payment ADD COLUMN risk_score INT;
ALTER TABLE payment ADD COLUMN risk_signals JSONB;
CREATE INDEX payment_card_history ON payment (card_fingerprint, created_at) WHERE card_fingerprint IS NOT NULL;

CREATE TABLE blocked_card (
    id               UUID PRIMARY KEY,
    merchant_id      UUID        NOT NULL REFERENCES merchant (id),
    card_fingerprint TEXT        NOT NULL,
    card_last4       CHAR(4)     NOT NULL,
    reason           TEXT        NOT NULL,
    created_at       TIMESTAMPTZ NOT NULL,
    UNIQUE (merchant_id, card_fingerprint)
);
