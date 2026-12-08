-- Dashboard users (ADR 0021). A user belongs to one merchant; e-mail addresses are unique across merchants.
CREATE TABLE merchant_user (
    id            UUID PRIMARY KEY,
    merchant_id   UUID        NOT NULL REFERENCES merchant (id),
    email         TEXT        NOT NULL UNIQUE,
    name          TEXT        NOT NULL,
    role          TEXT        NOT NULL CHECK (role IN ('OWNER', 'VIEWER')),
    password_hash TEXT        NOT NULL,
    created_at    TIMESTAMPTZ NOT NULL
);

CREATE INDEX merchant_user_merchant ON merchant_user (merchant_id);

-- Only the SHA-256 of a session token is stored. Removing a user ends their sessions.
CREATE TABLE user_session (
    id         UUID PRIMARY KEY,
    user_id    UUID        NOT NULL REFERENCES merchant_user (id) ON DELETE CASCADE,
    token_hash TEXT        NOT NULL UNIQUE,
    expires_at TIMESTAMPTZ NOT NULL,
    created_at TIMESTAMPTZ NOT NULL
);

CREATE INDEX user_session_user ON user_session (user_id);
CREATE INDEX user_session_expiry ON user_session (expires_at);

-- A pending invite per address and merchant; accepting it deletes the row.
CREATE TABLE merchant_invite (
    id          UUID PRIMARY KEY,
    merchant_id UUID        NOT NULL REFERENCES merchant (id),
    email       TEXT        NOT NULL,
    role        TEXT        NOT NULL CHECK (role IN ('OWNER', 'VIEWER')),
    token_hash  TEXT        NOT NULL UNIQUE,
    invited_by  UUID        REFERENCES merchant_user (id) ON DELETE SET NULL,
    created_at  TIMESTAMPTZ NOT NULL,
    expires_at  TIMESTAMPTZ NOT NULL,
    UNIQUE (merchant_id, email)
);

CREATE INDEX merchant_invite_expiry ON merchant_invite (expires_at);

-- Failed sign-ins per e-mail address typed (its SHA-256), whether or not a user has it.
CREATE TABLE user_sign_in_throttle (
    email_hash      TEXT PRIMARY KEY,
    failed_sign_ins INT NOT NULL,
    locked_until    TIMESTAMPTZ,
    last_failed_at  TIMESTAMPTZ
);
