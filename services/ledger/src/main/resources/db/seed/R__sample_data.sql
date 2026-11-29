-- Sample data for the local sandbox (loaded only by compose.yaml). Safe to re-run.
INSERT INTO account (id, code, name, type, currency, allow_negative) VALUES
    ('00000000-0000-4000-8000-000000000001', 'sandbox:cash', 'Sandbox cash (settlement bank)', 'ASSET', 'BRL', true),
    ('00000000-0000-4000-8000-000000000002', 'sandbox:revenue:fees', 'Sandbox fee revenue', 'REVENUE', 'BRL', false),
    ('00000000-0000-4000-8000-000000000003', 'sample:customer:ana:wallet', 'Sample customer Ana - wallet', 'LIABILITY', 'BRL', false),
    ('00000000-0000-4000-8000-000000000004', 'sample:customer:bruno:wallet', 'Sample customer Bruno - wallet', 'LIABILITY', 'BRL', false),
    -- Used by the payments service (vintem.payments.ledger.*).
    ('00000000-0000-4000-8000-000000000005', 'sandbox:card:receivables', 'Sandbox card receivables (acquirer)', 'ASSET', 'BRL', true),
    ('00000000-0000-4000-8000-000000000006', 'sandbox:pix:settlement', 'Sandbox Pix settlement account', 'ASSET', 'BRL', true),
    ('00000000-0000-4000-8000-000000000007', 'sample:merchant:padaria:wallet', 'Sample merchant Padaria Central - wallet', 'LIABILITY', 'BRL', false)
ON CONFLICT (code) DO NOTHING;

-- Opening deposit of R$ 1.500,00 into Ana's wallet, written exactly as the service would.
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM journal_entry WHERE idempotency_key = 'seed:opening-deposit:ana') THEN
        INSERT INTO journal_entry (id, idempotency_key, request_hash, description)
        VALUES ('00000000-0000-4000-9000-000000000001', 'seed:opening-deposit:ana', 'seed', 'Sample opening deposit');

        UPDATE account SET balance_minor = balance_minor + 150000 WHERE code = 'sandbox:cash';
        UPDATE account SET balance_minor = balance_minor + 150000 WHERE code = 'sample:customer:ana:wallet';

        INSERT INTO posting (entry_id, account_id, direction, amount_minor, currency, balance_after_minor)
        SELECT '00000000-0000-4000-9000-000000000001', id, 'DEBIT', 150000, 'BRL', balance_minor
        FROM account WHERE code = 'sandbox:cash';
        INSERT INTO posting (entry_id, account_id, direction, amount_minor, currency, balance_after_minor)
        SELECT '00000000-0000-4000-9000-000000000001', id, 'CREDIT', 150000, 'BRL', balance_minor
        FROM account WHERE code = 'sample:customer:ana:wallet';
    END IF;
END
$$;
