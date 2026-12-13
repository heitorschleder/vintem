-- The sandbox's sample history (ADR 0024): which seed and window generated a merchant's sample payments.
-- completed_at stays null while generation runs; a rerun regenerates the same plan from the seed and resumes.
CREATE TABLE sample_history (
    merchant_id  UUID PRIMARY KEY REFERENCES merchant (id),
    seed         BIGINT      NOT NULL,
    first_day    DATE        NOT NULL,
    last_day     DATE        NOT NULL,
    time_zone    TEXT        NOT NULL,
    payments     INT         NOT NULL,
    created_at   TIMESTAMPTZ NOT NULL,
    completed_at TIMESTAMPTZ,
    CHECK (first_day <= last_day)
);
