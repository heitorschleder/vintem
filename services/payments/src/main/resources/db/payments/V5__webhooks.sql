-- Webhooks (ADR 0007). The secret is kept readable because every delivery is signed with it.
CREATE TABLE webhook_endpoint (
    id          UUID PRIMARY KEY,
    merchant_id UUID        NOT NULL REFERENCES merchant (id),
    url         TEXT        NOT NULL,
    secret      TEXT        NOT NULL,
    enabled     BOOLEAN     NOT NULL DEFAULT true,
    created_at  TIMESTAMPTZ NOT NULL
);

CREATE INDEX webhook_endpoint_merchant ON webhook_endpoint (merchant_id) WHERE enabled;

-- One event for one endpoint. Unique per (endpoint, event), so a redelivered Kafka event adds nothing.
CREATE TABLE webhook_delivery (
    id                   UUID PRIMARY KEY,
    endpoint_id          UUID        NOT NULL REFERENCES webhook_endpoint (id),
    merchant_id          UUID        NOT NULL REFERENCES merchant (id),
    event_id             UUID        NOT NULL,
    event_type           TEXT        NOT NULL,
    payload              JSONB       NOT NULL,
    status               TEXT        NOT NULL CHECK (status IN ('PENDING', 'SUCCEEDED', 'FAILED')),
    attempts             INT         NOT NULL DEFAULT 0,
    next_attempt_at      TIMESTAMPTZ NOT NULL,
    last_response_status INT,
    last_error           TEXT,
    created_at           TIMESTAMPTZ NOT NULL,
    completed_at         TIMESTAMPTZ,
    UNIQUE (endpoint_id, event_id)
);

CREATE INDEX webhook_delivery_due ON webhook_delivery (next_attempt_at) WHERE status = 'PENDING';
CREATE INDEX webhook_delivery_merchant ON webhook_delivery (merchant_id, created_at DESC, id DESC);

CREATE TABLE webhook_attempt (
    id              BIGSERIAL PRIMARY KEY,
    delivery_id     UUID        NOT NULL REFERENCES webhook_delivery (id),
    attempted_at    TIMESTAMPTZ NOT NULL,
    response_status INT,
    error           TEXT,
    duration_ms     INT         NOT NULL
);

CREATE INDEX webhook_attempt_delivery ON webhook_attempt (delivery_id, id);
