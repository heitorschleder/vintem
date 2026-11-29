-- Payments and idempotency keys belong to a merchant.

-- Payments made before merchants existed: one merchant per ledger account they paid into.
INSERT INTO merchant (id, name, ledger_account_id, created_at)
SELECT gen_random_uuid(), 'Merchant ' || merchant_account_id, merchant_account_id, now()
FROM (SELECT DISTINCT merchant_account_id FROM payment) accounts
ON CONFLICT (ledger_account_id) DO NOTHING;

ALTER TABLE payment ADD COLUMN merchant_id UUID REFERENCES merchant (id);
UPDATE payment p SET merchant_id = m.id FROM merchant m WHERE m.ledger_account_id = p.merchant_account_id;
ALTER TABLE payment ALTER COLUMN merchant_id SET NOT NULL;
CREATE INDEX payment_merchant_recent ON payment (merchant_id, created_at DESC, id DESC);

-- A key is unique per merchant, so two merchants can never replay each other's responses.
ALTER TABLE idempotency_record ADD COLUMN merchant_id UUID REFERENCES merchant (id);
UPDATE idempotency_record r SET merchant_id = p.merchant_id
FROM payment p
WHERE p.id = COALESCE((SELECT o.payment_id FROM payment_operation o WHERE o.id = r.operation_id),
                      CASE WHEN r.response_body->>'id' ~ '^[0-9a-f-]{36}$' THEN (r.response_body->>'id')::uuid END);
-- Claims that never produced a payment cannot be attributed to anyone; they only guarded failed requests.
DELETE FROM idempotency_record WHERE merchant_id IS NULL;
ALTER TABLE idempotency_record ALTER COLUMN merchant_id SET NOT NULL;
ALTER TABLE idempotency_record DROP CONSTRAINT idempotency_record_pkey;
ALTER TABLE idempotency_record ADD PRIMARY KEY (merchant_id, key);
