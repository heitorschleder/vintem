-- Runs once when the Postgres volume is created. The ledger uses the default database.
-- Databases added after a volume exists are also created by the postgres-init service in compose.yaml.
CREATE DATABASE payments OWNER vintem;
CREATE DATABASE wallet OWNER vintem;
