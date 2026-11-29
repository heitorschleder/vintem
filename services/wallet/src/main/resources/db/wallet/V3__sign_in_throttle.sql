-- Failed sign-ins are counted per CPF typed, whether or not a holder has it, so a lockout answers the
-- same for an unknown CPF and a known one. The CPF is stored as its SHA-256 hex digest.
CREATE TABLE sign_in_throttle (
    document_hash   TEXT PRIMARY KEY,
    failed_sign_ins INT         NOT NULL,
    locked_until    TIMESTAMPTZ
);

-- Replaced by sign_in_throttle.
ALTER TABLE holder DROP COLUMN failed_sign_ins;
ALTER TABLE holder DROP COLUMN locked_until;
