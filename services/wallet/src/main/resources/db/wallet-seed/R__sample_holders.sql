-- Sample account holders for the local sandbox (loaded only by compose.yaml and the tests). Safe to re-run.
-- Wallets are the ledger's sample accounts ...0003 (Ana) and ...0004 (Bruno).
-- CPFs are fake but pass the check digits. Password for both: vintem-sandbox (sample data, documented in the README).
INSERT INTO holder (id, name, document, ledger_account_id, password_hash) VALUES
    ('00000000-0000-4000-b000-000000000001', 'Ana Lima', '52998224725', '00000000-0000-4000-8000-000000000003',
     '$2y$10$YCwuMXh6rzfi2xKjl.xjYebyMLjvux4uVbTT4UsBBKSeGxIu/GVQK'),
    ('00000000-0000-4000-b000-000000000002', 'Bruno Souza', '11144477735', '00000000-0000-4000-8000-000000000004',
     '$2y$10$YCwuMXh6rzfi2xKjl.xjYebyMLjvux4uVbTT4UsBBKSeGxIu/GVQK')
ON CONFLICT (id) DO NOTHING;

INSERT INTO pix_key (key, type, holder_id) VALUES
    ('52998224725', 'CPF', '00000000-0000-4000-b000-000000000001'),
    ('ana.lima@example.com', 'EMAIL', '00000000-0000-4000-b000-000000000001'),
    ('+5511987650001', 'PHONE', '00000000-0000-4000-b000-000000000001'),
    ('3f1c2b4e-8a6d-4e0f-9b7a-2c5d8e1f4a60', 'RANDOM', '00000000-0000-4000-b000-000000000001'),
    ('11144477735', 'CPF', '00000000-0000-4000-b000-000000000002'),
    ('bruno.souza@example.com', 'EMAIL', '00000000-0000-4000-b000-000000000002'),
    ('+5521987650002', 'PHONE', '00000000-0000-4000-b000-000000000002'),
    ('b7e4d2a1-5c3f-4a8e-9d6b-1e2f3a4b5c6d', 'RANDOM', '00000000-0000-4000-b000-000000000002')
ON CONFLICT (key) DO NOTHING;
