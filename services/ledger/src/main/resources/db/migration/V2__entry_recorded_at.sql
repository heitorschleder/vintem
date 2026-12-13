-- created_at is when an entry took effect; recorded_at is when the ledger wrote it. They differ only for
-- sandbox backdated entries (vintem.ledger.backdated-entries, ADR 0024), which keep the audit trail honest.
ALTER TABLE journal_entry ADD COLUMN recorded_at TIMESTAMPTZ NOT NULL DEFAULT now();
-- Entries written before this column existed were recorded when they took effect.
UPDATE journal_entry SET recorded_at = created_at;
