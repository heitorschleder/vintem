# Vintém

A payments sandbox for Brazilian merchants: double-entry ledger, Pix and card flows, merchant API and
a digital account app. Nothing here moves real money. This repository is a portfolio project.

Status: the ledger service is in place. Payments, merchants, webhooks, the dashboard and the app
follow in later pull requests.

## Architecture

```
services/ledger    Spring Boot 3.5, Java 21, Postgres 16, Flyway
```

The ledger is the source of truth for every balance. Each change is a journal entry with two or more
postings whose debits equal their credits in each currency. Account balances are stored on the
account row and updated in the same transaction as the postings, with the involved rows locked.

- [ADR 0001](docs/adr/0001-product-name-and-repo-layout.md): product name and monorepo layout
- [ADR 0002](docs/adr/0002-materialized-balances-and-row-locking.md): stored balances and row locks
- [ADR 0003](docs/adr/0003-idempotent-journal-entries.md): idempotency keys on journal entries

Study guide in Portuguese: [docs/how-it-works.pt-BR.md](docs/how-it-works.pt-BR.md).

## Run locally

Requires Docker.

```bash
docker compose up --build
```

The ledger listens on `http://localhost:8410` (set `LEDGER_PORT` to change it). Compose loads sample
accounts: a sandbox cash account, a fee revenue account, and two sample customer wallets. Ana's
wallet starts with R$ 1.500,00.

Move R$ 25,00 from Ana to Bruno:

```bash
curl -s -X POST localhost:8410/journal-entries \
  -H 'Content-Type: application/json' \
  -H 'Idempotency-Key: demo-1' \
  -d '{
    "description": "Ana pays Bruno",
    "postings": [
      {"accountId": "00000000-0000-4000-8000-000000000003", "direction": "DEBIT",  "amountMinor": 2500, "currency": "BRL"},
      {"accountId": "00000000-0000-4000-8000-000000000004", "direction": "CREDIT", "amountMinor": 2500, "currency": "BRL"}
    ]
  }'
```

Send the same request again and you get the same entry back with `200` and
`Idempotent-Replayed: true`. The balance moves once.

Read Ana's balance and statement:

```bash
curl -s localhost:8410/accounts/00000000-0000-4000-8000-000000000003
curl -s localhost:8410/accounts/00000000-0000-4000-8000-000000000003/postings?limit=20
```

`docker compose down -v` removes the database volume.

## API

| Method | Path | Notes |
|---|---|---|
| `POST` | `/accounts` | `code`, `name`, `type` (`ASSET`, `LIABILITY`, `EQUITY`, `REVENUE`, `EXPENSE`), `currency`, `allowNegative` |
| `GET` | `/accounts/{id}` | Balance in minor units on the account's normal side |
| `POST` | `/journal-entries` | Requires `Idempotency-Key`. `201` new, `200` replay, `409` key reused with another body |
| `GET` | `/journal-entries/{id}` | Entry with its postings |
| `GET` | `/accounts/{id}/postings` | Newest first. `limit` 1 to 100 (default 50), `before` cursor from `nextBefore` |

Errors are `application/problem+json` with a stable `type`, for example
`https://vintem.dev/problems/insufficient-balance`. Other types: `validation`, `unbalanced-entry`,
`currency-mismatch`, `account-not-found`, `entry-not-found`, `idempotency-conflict`,
`duplicate-account-code`.

Amounts are integers in minor units (`2500` is R$ 25,00). There is no floating point anywhere in the
money path.

## Tests

Requires Docker (Testcontainers starts Postgres 16) and any JDK 17 or newer to run Gradle. The code
compiles for Java 21; Gradle downloads a JDK 21 if the machine has none.

```bash
./gradlew build
```

Besides API tests, the suite races 20 parallel debits against a balance that covers 10 of them,
runs opposite transfers between two accounts at the same time, sends one idempotency key from 10
threads, and then audits the whole ledger: debits equal credits per currency, and every stored
balance equals the replay of its postings.

## Decisions

See [`docs/adr/`](docs/adr/).

---

Built with AI under the direction and review of Heitor Schleder.
