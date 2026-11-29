# Vintém

A payments sandbox for Brazilian merchants: double-entry ledger, Pix and card flows, merchant API and
a digital account app. Nothing here moves real money. This repository is a portfolio project.

Status: the ledger and payments services are in place, with merchants and API keys, signed
webhooks, card antifraud rules, tracing and metrics, a documented load test and a merchant
dashboard. The digital account app follows in a later pull request.

## Architecture

```
services/ledger     Spring Boot 3.5, Java 21, Postgres 16, Flyway
services/payments   Spring Boot 3.5, Java 21, Postgres 16, Flyway, Kafka (outbox relay, webhook consumer)
apps/dashboard      Next.js 16, React 19, TypeScript; server-side calls to payments only
infra/              Tempo (traces), Prometheus (metrics), Grafana (dashboard), all in compose
load/               k6 load test
```

```
merchant ──HTTP (API key)──▶ payments ──HTTP (Idempotency-Key)──▶ ledger
                               │                                    │
                               ├── payments DB                      └── ledger DB
                               └── outbox ──relay──▶ Kafka topic vintem.payments.v1
                                                          │
merchant endpoint ◀──signed POST── dispatcher ◀── webhook_delivery ◀── webhook consumer
```

The ledger is the source of truth for every balance. Each change is a journal entry with two or more
postings whose debits equal their credits in each currency. Account balances are stored on the
account row and updated in the same transaction as the postings, with the involved rows locked.

- [ADR 0001](docs/adr/0001-product-name-and-repo-layout.md): product name and monorepo layout
- [ADR 0002](docs/adr/0002-materialized-balances-and-row-locking.md): stored balances and row locks
- [ADR 0003](docs/adr/0003-idempotent-journal-entries.md): idempotency keys on journal entries
- [ADR 0004](docs/adr/0004-payments-service-and-ledger-operations.md): payments service, recorded operations, API idempotency
- [ADR 0005](docs/adr/0005-transactional-outbox.md): transactional outbox to Kafka
- [ADR 0006](docs/adr/0006-merchants-and-api-keys.md): merchants, API keys, per-merchant data
- [ADR 0007](docs/adr/0007-webhooks.md): webhooks from the event stream, signed and retried
- [ADR 0008](docs/adr/0008-antifraud-rules.md): rules-based antifraud for card payments
- [ADR 0009](docs/adr/0009-observability.md): traces and metrics with Micrometer, OpenTelemetry, Tempo and Prometheus
- [ADR 0010](docs/adr/0010-merchant-dashboard.md): merchant dashboard as a backend-for-frontend

The payments service never touches balances. A capture, a Pix settlement or a refund is first
recorded as a `PENDING` operation, then posted to the ledger with the operation id as the ledger's
idempotency key, then applied. If the ledger is down the operation waits and is finished by a retry
or by a background job, and the money still moves once.

Every merchant call carries an API key, and a merchant only sees its own payments. Webhooks are fed
from the same Kafka topic as any other consumer and retried with exponential backoff, so a slow
merchant endpoint never slows down a payment. Card payments are scored by four rules before the
sandbox processor sees them.

Study guide in Portuguese: [docs/how-it-works.pt-BR.md](docs/how-it-works.pt-BR.md).

## Run locally

Requires Docker.

```bash
docker compose up --build
```

The ledger listens on `http://localhost:8410`, payments on `http://localhost:8411` and the merchant
dashboard on `http://localhost:8412` (set `LEDGER_PORT` / `PAYMENTS_PORT` / `DASHBOARD_PORT` to change
them). Compose loads sample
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

Compose seeds a sample merchant, "Padaria Central (sample)", whose wallet is ledger account
`00000000-0000-4000-8000-000000000007`, with the sandbox API key below. Every payments call except
the sandbox and admin ones needs it:

```bash
export KEY='Authorization: Bearer vk_test_SamplePadariaCentralSandbox00001'
```

Create a Pix charge of R$ 45,90:

```bash
curl -s -X POST localhost:8411/payments/pix -H "$KEY" \
  -H 'Content-Type: application/json' -H 'Idempotency-Key: demo-pix-1' \
  -d '{"amountMinor": 4590, "currency": "BRL", "description": "Order 1001"}'
```

The response has `status: PENDING` and `pix.copyPaste`, a BR Code payload with the amount and a
25-character `txid`. The charge expires after `expiresInSeconds` (60 to 86400, default 1800).
Play the payer's bank and pay it (sandbox endpoint, no key):

```bash
curl -s -X POST localhost:8411/sandbox/pix/<txid>/pay
curl -s localhost:8410/accounts/00000000-0000-4000-8000-000000000007   # balanceMinor: 4590
```

Card: authorize R$ 120,00, capture it, refund R$ 20,00.

```bash
curl -s -X POST localhost:8411/payments/card -H "$KEY" \
  -H 'Content-Type: application/json' -H 'Idempotency-Key: demo-card-1' \
  -d '{"amountMinor": 12000, "currency": "BRL", "description": "Order 1002",
       "card": {"number": "4111111111111111", "expMonth": 12, "expYear": 2030, "cvc": "123", "holderName": "Ana Lima"}}'
curl -s -X POST localhost:8411/payments/<id>/capture -H "$KEY" -H 'Idempotency-Key: demo-cap-1'
curl -s -X POST localhost:8411/payments/<id>/refunds -H "$KEY" -H 'Idempotency-Key: demo-ref-1' \
  -H 'Content-Type: application/json' -d '{"amountMinor": 2000}'
curl -s "localhost:8411/payments?limit=10" -H "$KEY"
```

Sandbox cards (any future expiry, any CVC):

| Number | Result |
|---|---|
| `4111111111111111` (or any other Luhn-valid number) | `AUTHORIZED` |
| `4000000000070005` (ends in `0005`) | `DECLINED`, `do_not_honor` |
| `4000000000000051` (ends in `0051`) | `DECLINED`, `insufficient_funds` |
| any number with a past expiry | `DECLINED`, `expired_card` |
| a number that fails the Luhn check | `422 validation` |

Card numbers are never stored or logged; the payment keeps the last four digits and a keyed
fingerprint.

#### Webhooks

Start a receiver on your machine that prints what it gets and answers `200`:

```bash
python3 -c '
import http.server as h
class R(h.BaseHTTPRequestHandler):
    def do_POST(s):
        print(s.headers["webhook-id"], s.rfile.read(int(s.headers["content-length"])).decode(), flush=True)
        s.send_response(200); s.end_headers()
h.HTTPServer(("", 9000), R).serve_forever()'
```

Register it (the payments container reaches your machine as `host.docker.internal`). The response
holds the signing secret; it is not shown again:

```bash
curl -s -X POST localhost:8411/webhook-endpoints -H "$KEY" \
  -H 'Content-Type: application/json' -d '{"url": "http://host.docker.internal:9000/hooks"}'
```

Create or capture a payment and the receiver prints the event within a second or two. Stop the
receiver, refund something, and look at the delivery log: the attempt failed and the next one is
scheduled 15 s later, then 30 s, 60 s and so on (8 attempts in total). Start the receiver again and
the next attempt goes through.

```bash
curl -s "localhost:8411/webhook-deliveries?status=PENDING" -H "$KEY"
curl -s localhost:8411/webhook-deliveries/<id> -H "$KEY"            # every attempt
curl -s -X POST localhost:8411/webhook-deliveries/<id>/retry -H "$KEY" # a FAILED one, by hand
```

Each request carries `webhook-id` (the event id, the same on every retry: dedupe on it),
`webhook-timestamp` and `webhook-signature`, following the Standard Webhooks spec: `v1,` + base64
HMAC-SHA256 of `<webhook-id>.<webhook-timestamp>.<body>` with the base64-decoded part of the
`whsec_` secret as key.

#### Antifraud

Card payments carry `risk: {score, signals}`. A score of 100 or more declines the payment with
`risk_declined` before the processor is called:

| Rule | Fires when | Points |
|---|---|---|
| `high_amount` | amount ≥ R$ 5.000,00 | 40 |
| `card_velocity` | 5 or more payments with this card in the last 10 minutes (any merchant) | 60 |
| `repeated_declines` | 3 or more processor declines for this card in the last hour | 100 |
| `blocked_card` | the merchant blocked this card | 100 |

Try it: pay four times with `4000000000000051` (declined by the processor three times, then
`risk_declined`). Or block the card of a payment and pay with it again:

```bash
curl -s -X POST localhost:8411/risk/blocked-cards -H "$KEY" \
  -H 'Content-Type: application/json' -d '{"paymentId": "<id>", "reason": "Chargeback"}'
```

#### Dashboard

Open `http://localhost:8412` and sign in with the sample key above
(`vk_test_SamplePadariaCentralSandbox00001`). The dashboard lists the merchant's payments and lets
it capture, void and refund them, create and revoke API keys, add and delete webhook endpoints, and
read the delivery log with every attempt and a manual retry for failed deliveries.

The dashboard is a Next.js server: the browser never sees the API key. It stays in an `httpOnly`
cookie and only server code calls the payments API with it ([ADR 0010](docs/adr/0010-merchant-dashboard.md)).
Each payment form carries its own idempotency key, so a double click refunds once. Dates are shown in
`DASHBOARD_TIME_ZONE` (default `America/Sao_Paulo`).

Develop it outside Docker against the compose services:

```bash
cd apps/dashboard
npm ci
PAYMENTS_BASE_URL=http://localhost:8411 npm run dev   # http://localhost:8412
```

#### More merchants

Create a merchant on any other BRL liability account of the ledger (Bruno's sample wallet here). The
response holds its first API key:

```bash
curl -s -X POST localhost:8411/admin/merchants -H 'X-Admin-Token: sandbox-admin-token' \
  -H 'Content-Type: application/json' \
  -d '{"name": "Livraria Norte", "ledgerAccountId": "00000000-0000-4000-8000-000000000004"}'
```

The admin token is a sandbox value set in `compose.yaml` (`PAYMENTS_ADMIN_TOKEN`). Without one the
admin API is off.

Watch the events:

```bash
docker compose exec kafka /opt/kafka/bin/kafka-console-consumer.sh \
  --bootstrap-server localhost:9092 --topic vintem.payments.v1 --from-beginning --property print.key=true
```

`docker compose down -v` removes the database volume. If you ran an older version of this compose
file, run it once before `up`: the database user changed to `vintem`. Payments created before
merchants existed are moved to one merchant per wallet by the migrations.

## Observability

`docker compose up` also starts Tempo, Prometheus and Grafana.

| | URL |
|---|---|
| Grafana, *Vintém payments* dashboard (home page, no login) | <http://localhost:3410> |
| Prometheus | <http://localhost:9410> |

Set `GRAFANA_PORT` / `PROMETHEUS_PORT` to change them. Both listen on `127.0.0.1` only, so other
machines on your network cannot open them: Grafana gives anonymous visitors admin rights, and
Prometheus has no login.

**Traces.** Both services trace with Micrometer and OpenTelemetry and send spans to Tempo. A
merchant call is one trace across services and across the asynchronous part: the payments
request, the ledger posting, then the outbox publish, the Kafka send and the webhook consumer. The
request's `traceparent` is saved on the outbox row, so the relay continues the same trace. Each
webhook attempt is a trace of its own (`webhook.send`) tagged with the event id. In Grafana, open
*Explore → Tempo* and search by service, or click an exemplar dot on a latency panel. Log lines
carry `traceId` and `spanId`, so `docker compose logs payments` leads to a trace too.

**Metrics.** Prometheus scrapes `/actuator/prometheus` on both services every 5 s. Beyond request
latency (p50/p95/p99 per route), errors, connection pools and JVM metrics, payments exports:

| Metric | Labels | Meaning |
|---|---|---|
| `vintem_payments_total` | `method`, `status`, `reason` | New payments, counted after commit (replays are not counted) |
| `vintem_risk_signals_total` | `rule` | Antifraud rules that fired |
| `vintem_outbox_pending`, `vintem_outbox_oldest_age_seconds` | | Events not yet on Kafka, and how long the oldest has waited |
| `vintem_outbox_published_total` | `result` | Relay publishes and failures |
| `vintem_webhooks_attempts_seconds` | `result` (`success`, `http_error`, `network_error`) | Webhook send time and count |
| `vintem_webhooks_backlog` | | Deliveries still pending |

**Ledger latency has two panels.** *Ledger calls from payments* is the payments service's HTTP
client timer: the whole round trip. *Ledger server time* is the ledger's own timer, which starts
when a ledger worker thread picks up the request. When the first climbs and the second stays flat,
the time is spent before the ledger starts handling the request or after it answers: network, new
connections, or requests queued for a ledger worker thread.

Health checks and scrapes are not traced or counted. If Tempo is down, spans are dropped and
payments keep working.

## Load test

[k6](load/payments.js) runs a merchant's mix against payments: card authorize and capture, Pix
charge and payment, payment lists, and retries with the same idempotency key.

```bash
docker compose --profile load run --rm k6                        # 50 iterations/s, 2 min
RATE=300 DURATION=1m RAMP=20s docker compose --profile load run --rm k6
```

Results on an Apple M3 Pro laptop, with the whole stack and k6 in Docker
([method, analysis and raw summaries](docs/load-test.md)):

| Iterations/s | Requests/s | p50 | p95 | p99 | Failed |
|---:|---:|---:|---:|---:|---:|
| 50 | 86 | 3.1 ms | 8.8 ms | 14.4 ms | 0 % |
| 300 | 498 | 2.3 ms | 9.1 ms | 68.5 ms | 0 % |
| 600 | 995 | 2.7 ms | 29.0 ms | 163.9 ms | 0 % |
| 1000 | 1,146 | 94.2 ms | 559.3 ms | 756.8 ms | 0 % |

It holds up to about 600 iterations/s. Past that, postings to the one merchant wallet in the test
wait on each other's row locks in the ledger. The test also found two defects, both fixed: the
outbox relay could only publish about 200 events/s, so at high load webhooks fell minutes behind;
and each capture scanned the whole idempotency table, because a lookup column had no index.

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

Every request needs `Authorization: Bearer <API key>`, except `/sandbox/*`, `/admin/*` and
`/actuator/*` (health and metrics). Every payment `POST` requires `Idempotency-Key` (1 to 255 characters), scoped
to the merchant. A repeated key returns the first response again with `Idempotent-Replayed: true`.
Another merchant's payment, key, endpoint or delivery answers `404`.

| Method | Path | Notes |
|---|---|---|
| `POST` | `/payments/card` | `amountMinor`, `currency` (`BRL`), `description`, `card`. `201` `AUTHORIZED` or `DECLINED`, with `risk` |
| `POST` | `/payments/pix` | `amountMinor`, `currency`, `description`, `expiresInSeconds`. `201` `PENDING` |
| `GET` | `/payments` | Newest first. `limit` 1 to 100 (default 20), `startingAfter=<payment id>`; returns `data`, `hasMore` |
| `GET` | `/payments/{id}` | A `PENDING` Pix charge past its expiry reads as `EXPIRED` |
| `POST` | `/payments/{id}/capture` | Optional `amountMinor` up to the authorized amount (default all). Once |
| `POST` | `/payments/{id}/void` | `AUTHORIZED` only. No money moves |
| `POST` | `/payments/{id}/refunds` | `amountMinor`; partial refunds add up to the captured amount |
| `GET` | `/merchant` | The calling merchant (`id`, `name`, `ledgerAccountId`) and `apiKeyId`, the key the request used |
| `GET` `POST` | `/api-keys` | List (hint, label, `lastUsedAt`, `revokedAt`) or create (`label`; `201` with `key`, shown once) |
| `DELETE` | `/api-keys/{id}` | Revoke. `409 last-api-key` for the only active key |
| `GET` `POST` | `/webhook-endpoints` | List or create (`url`; `201` with `secret`, shown once). At most 5 |
| `DELETE` | `/webhook-endpoints/{id}` | Stops deliveries; pending ones become `FAILED` |
| `GET` | `/webhook-deliveries` | Newest first. Filters `endpointId`, `status` (`PENDING`, `SUCCEEDED`, `FAILED`), `limit` |
| `GET` | `/webhook-deliveries/{id}` | With every attempt: time, response status or error, duration |
| `POST` | `/webhook-deliveries/{id}/retry` | `FAILED` only. `202`, due now with 8 new attempts |
| `GET` `POST` | `/risk/blocked-cards` | List, or block the card of one of your card payments (`paymentId`, `reason`). `201` new, `200` already blocked |
| `DELETE` | `/risk/blocked-cards/{id}` | Unblock |
| `POST` | `/sandbox/pix/{txid}/pay` | Sandbox: the payer's bank sends the Pix |
| `POST` | `/admin/merchants` | Operator: `X-Admin-Token`, `name`, `ledgerAccountId` (BRL `LIABILITY`). `201` with the first key |

Statuses: card `AUTHORIZED → CAPTURED → PARTIALLY_REFUNDED → REFUNDED`, `AUTHORIZED → VOIDED`,
`DECLINED`; Pix `PENDING → PAID → PARTIALLY_REFUNDED → REFUNDED`, or `EXPIRED`.

Ledger entries: a capture or a Pix settlement debits the sandbox clearing account
(`sandbox:card:receivables` or `sandbox:pix:settlement`) and credits the merchant wallet; a refund
does the reverse and fails with `422 insufficient-balance` if the wallet no longer has the money.

Payments problem types: `unauthenticated` (`401`), `validation`, `payment-not-found`,
`unsupported-currency`, `merchant-account-invalid`, `merchant-exists`, `api-key-not-found`,
`last-api-key`, `endpoint-not-found`, `endpoint-limit`, `delivery-not-found`,
`blocked-card-not-found`, `invalid-state`, `amount-exceeds-available`, `pix-charge-expired`,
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

P3 added: requests without a valid key, another merchant's payments and keys (404, and the same
`Idempotency-Key` used by two merchants creates two payments), key revocation, each risk rule
including the decline window clearing after an hour, the card blocklist, the Standard Webhooks
reference signature, fan-out deduplication when Kafka delivers an event twice, the real path from
the outbox through Kafka to a delivery row, retries with backoff against a local receiver
(500, then 200; always 503 until `FAILED`; connection refused), and two dispatchers racing over 10
deliveries (each sent once).

P4 added: one trace from a capture request through the ledger, the outbox and Kafka to the webhook
consumer; outbox rows without a trace starting a new one; no traces for health checks and scrapes;
payment counters that skip replays and rolled-back transactions; outbox and webhook metrics; a
relay run that drains more than one batch; and query-plan checks that the idempotency lookups use
an index.

### Dashboard

Requires Node 20.9 or newer.

```bash
cd apps/dashboard
npm ci
npm run lint && npm run typecheck && npm test   # unit tests (Vitest)
npm run e2e                                     # end-to-end (Playwright), against a running stack
```

`npm run e2e` needs `docker compose up --build` first and a Chromium for Playwright
(`npx playwright install chromium`). Each test creates its own merchant through the admin API. The
suite signs in with a wrong key, lists and opens payments, checks that another merchant's payment is
not found, submits one refund form twice and checks that the money moved once, has a too-large refund
refused, creates a key that is shown once, revokes the session's own key and lands on the sign-in
page, revokes the session's key through the API and then opens a page and submits a form (both land
on sign-in), adds the fifth webhook endpoint and sees its secret, confirms the delete of an endpoint
that is already gone, and follows a webhook delivery to a closed port. `DASHBOARD_URL`, `PAYMENTS_URL` and
`LEDGER_URL` override the default ports.

## Decisions

See [`docs/adr/`](docs/adr/).

---

Built with AI under the direction and review of Heitor Schleder.
