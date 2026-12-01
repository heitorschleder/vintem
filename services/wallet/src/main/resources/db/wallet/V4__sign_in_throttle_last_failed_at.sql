-- When the document last failed a sign-in, so the cleanup (ADR 0017) can delete rows that have been idle
-- for a day. Rows already counting failures or locked get the upgrade time: they are kept for another day
-- instead of being forgotten by the first cleanup run.
ALTER TABLE sign_in_throttle ADD COLUMN last_failed_at TIMESTAMPTZ;
UPDATE sign_in_throttle SET last_failed_at = now() WHERE failed_sign_ins > 0 OR locked_until IS NOT NULL;
