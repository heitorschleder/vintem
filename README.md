# Vintém

A payments sandbox for Brazilian merchants: double-entry ledger, Pix and card flows, merchant API and
a digital account app. Nothing here moves real money. This repository is a portfolio project.

Status: the ledger and payments services are in place. Merchants and API keys, webhooks, the
dashboard and the app follow in later pull requests.

## Architecture

```
services/ledger     Spring Boot 3.5, Java 21, Postgres 16, Flyway
services/payments   Spring Boot 3.5, Java 21, Postgres 16, Flyway, Kafka (outbox relay)
```

```
client ──HTTP──▶ payments ──HTTP (Idempotency-Key)──▶ ledger
                    │                                    │
                    ├── payments DB                      └── ledger DB
                    └── outbox ──relay──▶ Kafka topic vintem.payments.v1
```

The ledger is the source of truth for every balance. Each change is a journal entry with two or more
postings whose debits equal their credits in each currency. Account balances are stored on the
account row and updated in the same transaction as the postings, with the involved rows locked.

- [ADR 0001](docs/adr/0001-product-name-and-repo-layout.md): product name and monorepo layout
- [ADR 0002](docs/adr/0002-materialized-balances-and-row-locking.md): stored balances and row locks
- [ADR 0003](docs/adr/0003-idempotent-journal-entries.md): idempotency keys on journal entries
- [ADR 0004](docs/adr/0004-payments-service-and-ledger-operations.md): payments service, recorded operations, API idempotency
- [ADR 0005](docs/adr/0005-transactional-outbox.md): transactional outbox to Kafka

The payments service never touches balances. A capture, a Pix settlement or a refund is first
recorded as a `PENDING` operation, then posted to the ledger with the operation id as the ledger's
idempotency key, then applied. If the ledger is down the operation waits and is finished by a retry
or by a background job, and the money still moves once.

Study guide in Portuguese: [docs/how-it-works.pt-BR.md](docs/how-it-works.pt-BR.md).

## Run locally

Requires Docker.

```bash
docker compose up --build
```

The ledger listens on `http://localhost:8410` and payments on `http://localhost:8411` (set
`LEDGER_PORT` / `PAYMENTS_PORT` to change them). Compose loads sample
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

### Payments walkthrough

The sample merchant wallet is `00000000-0000-4000-8000-000000000007` ("Sample merchant Padaria
Central"). Create a Pix charge of R$ 45,90:

```bash
curl -s -X POST localhost:8411/payments/pix \
  -H 'Content-Type: application/json' -H 'Idempotency-Key: demo-pix-1' \
  -d '{"merchantAccountId": "00000000-0000-4000-8000-000000000007", "amountMinor": 4590,
       "currency": "BRL", "description": "Order 1001"}'
```

The response has `status: PENDING` and `pix.copyPaste`, a BR Code payload with the amount and a
25-character `txid`. The charge expires after `expiresInSeconds` (60 to 86400, default 1800).
Play the payer's bank and pay it (sandbox endpoint):

```bash
curl -s -X POST localhost:8411/sandbox/pix/<txid>/pay
curl -s localhost:8410/accounts/00000000-0000-4000-8000-000000000007   # balanceMinor: 4590
```

Card: authorize R$ 120,00, capture it, refund R$ 20,00.

```bash
curl -s -X POST localhost:8411/payments/card \
  -H 'Content-Type: application/json' -H 'Idempotency-Key: demo-card-1' \
  -d '{"merchantAccountId": "00000000-0000-4000-8000-000000000007", "amountMinor": 12000,
       "currency": "BRL", "description": "Order 1002",
       "card": {"number": "4111111111111111", "expMonth": 12, "expYear": 2030, "cvc": "123", "holderName": "Ana Lima"}}'
curl -s -X POST localhost:8411/payments/<id>/capture -H 'Idempotency-Key: demo-cap-1'
curl -s -X POST localhost:8411/payments/<id>/refunds -H 'Idempotency-Key: demo-ref-1' \
  -H 'Content-Type: application/json' -d '{"amountMinor": 2000}'
```

Sandbox cards (any future expiry, any CVC):

| Number | Result |
|---|---|
| `4111111111111111` (or any other Luhn-valid number) | `AUTHORIZED` |
| `4000000000070005` (ends in `0005`) | `DECLINED`, `do_not_honor` |
| `4000000000000051` (ends in `0051`) | `DECLINED`, `insufficient_funds` |
| any number with a past expiry | `DECLINED`, `expired_card` |
| a number that fails the Luhn check | `422 validation` |

Card numbers are never stored or logged; the payment keeps the last four digits.

Watch the events:

```bash
docker compose exec kafka /opt/kafka/bin/kafka-console-consumer.sh \
  --bootstrap-server localhost:9092 --topic vintem.payments.v1 --from-beginning --property print.key=true
```

`docker compose down -v` removes the database volume. If you ran an older version of this compose
file, run it once before `up`: the database user changed to `vintem`.

## API

### Ledger (`:8410`)

| Method | Path | Notes |
|---|---|---|
| `POST` | `/accounts` | `code`, `name`, `type` (`ASSET`, `LIABILITY`, `EQUITY`, `REVENUE`, `EXPENSE`), `currency`, `allowNegative` |
| `GET` | `/accounts/{id}` | Balance in minor units on the account's normal side |
| `POST` | `/journal-entries` | Requires `Idempotency-Key`. `201` new, `200` replay, `409` key reused with another body |
| `GET` | `/journal-entries/{id}` | Entry with its postings |
| `GET` | `/accounts/{id}/postings` | Newest first. `limit` 1 to 100 (default 50), `before` cursor from `nextBefore` |

### Payments (`:8411`)

Every `POST` except the sandbox one requires `Idempotency-Key` (1 to 255 characters). A repeated
key returns the first response again with `Idempotent-Replayed: true`.

| Method | Path | Notes |
|---|---|---|
| `POST` | `/payments/card` | `merchantAccountId`, `amountMinor`, `currency` (`BRL`), `description`, `card`. `201` `AUTHORIZED` or `DECLINED` |
| `POST` | `/payments/pix` | `merchantAccountId`, `amountMinor`, `currency`, `description`, `expiresInSeconds`. `201` `PENDING` |
| `GET` | `/payments/{id}` | A `PENDING` Pix charge past its expiry reads as `EXPIRED` |
| `POST` | `/payments/{id}/capture` | Optional `amountMinor` up to the authorized amount (default all). Once |
| `POST` | `/payments/{id}/void` | `AUTHORIZED` only. No money moves |
| `POST` | `/payments/{id}/refunds` | `amountMinor`; partial refunds add up to the captured amount |
| `POST` | `/sandbox/pix/{txid}/pay` | Sandbox: the payer's bank sends the Pix |

Statuses: card `AUTHORIZED → CAPTURED → PARTIALLY_REFUNDED → REFUNDED`, `AUTHORIZED → VOIDED`,
`DECLINED`; Pix `PENDING → PAID → PARTIALLY_REFUNDED → REFUNDED`, or `EXPIRED`.

Ledger entries: a capture or a Pix settlement debits the sandbox clearing account
(`sandbox:card:receivables` or `sandbox:pix:settlement`) and credits the merchant wallet; a refund
does the reverse and fails with `422 insufficient-balance` if the wallet no longer has the money.

Payments problem types: `validation`, `payment-not-found`, `unsupported-currency`,
`merchant-account-invalid`, `invalid-state`, `amount-exceeds-available`, `pix-charge-expired`,
`insufficient-balance`, `idempotency-conflict`, `idempotency-in-progress`, and
`ledger-unavailable` (`503` with `Retry-After`; retry with the same key).

### Errors

Errors are `application/problem+json` with a stable `type`, for example
`https://vintem.dev/problems/insufficient-balance`. Other types: `validation`, `unbalanced-entry`,
`currency-mismatch`, `account-not-found`, `entry-not-found`, `idempotency-conflict`,
`duplicate-account-code`.

Amounts are integers in minor units (`2500` is R$ 25,00). There is no floating point anywhere in the
money path.

## Tests

Requires Docker (Testcontainers starts Postgres 16 and Kafka) and any JDK 17 or newer to run Gradle. The code
compiles for Java 21; Gradle downloads a JDK 21 if the machine has none.

```bash
./gradlew build
```

Besides API tests, the suite races 20 parallel debits against a balance that covers 10 of them,
runs opposite transfers between two accounts at the same time, sends one idempotency key from 10
threads, and then audits the whole ledger: debits equal credits per currency, and every stored
balance equals the replay of its postings.

The payments tests run against the real ledger, started in the same JVM, plus real Postgres and
Kafka containers. They cover the card and Pix state machines, replays and key conflicts, 10 parallel
refunds of 30 against a capture of 100 (exactly 3 succeed), 10 parallel captures (one ledger
entry), a ledger outage in the middle of a capture (503, then the retry or the resumer finishes it
with one entry), a refund the merchant can no longer cover, and Kafka refusing events (they stay
queued and go out in order later).

## Decisions

See [`docs/adr/`](docs/adr/).

---

Built with AI under the direction and review of Heitor Schleder.
