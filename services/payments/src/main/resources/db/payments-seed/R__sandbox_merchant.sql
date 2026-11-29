-- Sample merchant for the local sandbox (loaded only by compose.yaml and the tests). Safe to re-run.
-- Its wallet is the sample ledger account 00000000-0000-4000-8000-000000000007.
-- API key: vk_test_SamplePadariaCentralSandbox00001 (sample data, documented in the README).
INSERT INTO merchant (id, name, ledger_account_id, created_at)
VALUES ('00000000-0000-4000-a000-000000000001', 'Padaria Central (sample)', '00000000-0000-4000-8000-000000000007', now())
ON CONFLICT (ledger_account_id) DO NOTHING;

INSERT INTO api_key (id, merchant_id, label, secret_hash, hint, created_at)
SELECT '00000000-0000-4000-a000-000000000002', m.id, 'Sample key',
       encode(sha256(convert_to('vk_test_SamplePadariaCentralSandbox00001', 'UTF8')), 'hex'), '0001', now()
FROM merchant m
WHERE m.ledger_account_id = '00000000-0000-4000-8000-000000000007'
ON CONFLICT (secret_hash) DO NOTHING;
