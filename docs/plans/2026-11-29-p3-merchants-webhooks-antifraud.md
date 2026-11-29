# P3 — Merchants, API Keys, Webhooks, Antifraud Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Make Vintém payments multi-tenant: merchants authenticate with API keys and only see
their own payments; every payment event reaches the merchant's webhook endpoints, signed and
retried with backoff; card payments pass through a small rules-based antifraud engine.

**Architecture:** All of it lives in `services/payments` (same database, new packages
`merchant`, `webhook`, `risk`). The webhook side reads `vintem.payments.v1` from Kafka like any
other consumer would (dedupe on event id), writes one `webhook_delivery` row per endpoint, and a
dispatcher sends due deliveries under a lease, so a slow merchant endpoint never touches the
payment write path. Risk rules run inside the card-authorization transaction, before the sandbox
processor is called.

**Tech Stack:** Java 21, Spring Boot 3.5.16, `JdbcClient`, Flyway, spring-kafka (`@KafkaListener`),
JDK `HttpClient` for webhook sends, JDK `HttpServer` as the test receiver, Testcontainers.

**Spec:** `docs/superpowers/specs/2026-11-29-portfolio-roadmap-design.md` (Vitrine 1 — Pay: "webhooks
com retry/backoff, regras antifraude, API keys multi-tenant"), backlog item P3. Builds on P2
(`docs/plans/2026-11-29-p2-payments.md` in the repo; branch `p2-payments`, PR #2 not merged yet).

## Global Constraints

- Java 21 toolchain, Spring Boot 3.x, Gradle Kotlin DSL, Postgres 16, Kafka KRaft single broker.
- Money as integer minor units; BRL only.
- Fresh clone → `docker compose up` + README steps work with no manual setup (Flyway + seed).
- Public text in English; `docs/how-it-works.pt-BR.md` in Portuguese.
- No brand/name/logo of reference companies. Signing follows the open Standard Webhooks spec.
- Every commit ends with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.
- `CLAUDE.md` binding: no dead code, no silenced errors, no premature abstractions.
- Card numbers are never stored or logged; only `last4` and a keyed fingerprint (HMAC).
- API keys are never stored in plain text; only SHA-256 of the full key.

## Review Focus

1. Merchant B uses merchant A's payment id or reuses A's `Idempotency-Key` → 404 / a fresh request, never A's data. (Task 2 tests)
2. The same Kafka event delivered twice to the fan-out → one delivery per endpoint. (Task 7 test)
3. Receiver down or answering 500 → attempts logged, retried on the backoff schedule, `FAILED` after max attempts, manual retry revives it. (Tasks 8, 9 tests)
4. Two dispatchers running at once → each delivery sent once per attempt (lease). (Task 8 test)
5. Revoked key, malformed key, missing header → 401 problem+json, no work done; revoking the last active key → 409. (Tasks 2, 3 tests)

---

## Domain decisions

**Merchants & keys**
- `merchant(id UUID PK, name TEXT, ledger_account_id UUID UNIQUE NOT NULL, created_at)`.
- `api_key(id UUID PK, merchant_id FK, label TEXT, secret_hash TEXT UNIQUE (sha256 hex of the full key), hint CHAR(4) (last 4 chars), created_at, last_used_at, revoked_at)`.
- Key format `vk_test_` + 32 chars of `[A-Za-z0-9]` from `SecureRandom` (~190 bits; a fast hash is enough
  for random secrets of this size — ADR 0006). Header `Authorization: Bearer <key>`.
- Admin API `POST /admin/merchants {name, ledgerAccountId}` guarded by header `X-Admin-Token` equal to
  `vintem.payments.admin-token` (env `PAYMENTS_ADMIN_TOKEN`). Blank token config → admin API answers 404.
  Validates the ledger account (BRL LIABILITY, reusing P2's check) → 201 `{merchant:{id,name,ledgerAccountId,createdAt}, apiKey:{id,label,hint,createdAt,key}}`.
  Ledger account already used → 409 `merchant-exists`.
- Auth filter applies to every path except `/admin/**`, `/sandbox/**`, `/actuator/**`. Failure → 401
  `unauthenticated` problem+json + `WWW-Authenticate: Bearer`.
- Payments: requests drop `merchantAccountId` (the key decides the merchant); responses replace
  `merchantAccountId` with `merchantId`. Payment rows get `merchant_id`. Other merchant's payment → 404 `payment-not-found`.
- Idempotency records keyed by `(merchant_id, key)`.
- `GET /payments?limit=20&startingAfter=<paymentId>` newest first (keyset on `created_at DESC, id DESC`),
  `limit` 1–100 → `{data:[PaymentResponse], hasMore}`.
- Sandbox seed (compose and tests, Flyway location `classpath:db/payments-seed`): merchant
  `00000000-0000-4000-a000-000000000001` "Padaria Central (sample)" on ledger account
  `00000000-0000-4000-8000-000000000007`, key `vk_test_SamplePadariaCentralSandbox00001`, label "Sample key".

**Antifraud (card payments only)** — Pix charges are created by the merchant and paid from the payer's
bank, which runs its own checks (ADR 0008).
- `card_fingerprint = hex(HMAC-SHA256(vintem.payments.risk.card-fingerprint-key, PAN))`.
- Rules, weights in `vintem.payments.risk.*`:
  | rule | fires when | score |
  |---|---|---|
  | `high_amount` | amount ≥ `high-amount-minor` (500000) | 40 |
  | `card_velocity` | ≥ `velocity-max` (5) card payments with this fingerprint, any merchant, in the last `velocity-window` (10m) | 60 |
  | `repeated_declines` | ≥ `declines-max` (3) processor declines (not `risk_declined`) for this fingerprint in the last `declines-window` (1h) | 100 |
  | `blocked_card` | fingerprint on this merchant's blocklist | 100 |
- Score = sum; ≥ `decline-score` (100) → `DECLINED`, `declineReason = risk_declined`, processor not called.
- Stored: `risk_score INT`, `risk_signals JSONB` on payment. Response for cards: `risk:{score, signals:[{rule,score,reason}]}`; `null` for Pix.
- Blocklist: `blocked_card(id, merchant_id, card_fingerprint, card_last4, reason, created_at, UNIQUE(merchant_id, card_fingerprint))`.
  `POST /risk/blocked-cards {paymentId, reason}` (201 new / 200 existing), `GET /risk/blocked-cards`, `DELETE /risk/blocked-cards/{id}` (204).

**Webhooks**
- `webhook_endpoint(id, merchant_id, url, secret, enabled, created_at)`; max 5 enabled per merchant (409 `endpoint-limit`).
  URL: absolute `http`/`https`, ≤ 2048 chars, no user-info, else 422 `validation`. Private hosts are allowed in the sandbox (ADR 0007 notes production must block them).
  `POST /webhook-endpoints {url}` → 201 with `secret` (only time it is shown); `GET` lists without secret; `DELETE /{id}` → `enabled=false`, its PENDING deliveries → FAILED "endpoint deleted".
- Secret `whsec_` + base64(24 random bytes). Signing (Standard Webhooks): headers `webhook-id: <event id>`,
  `webhook-timestamp: <unix seconds>`, `webhook-signature: v1,<base64(HMAC-SHA256(base64decode(secret without prefix), "{id}.{timestamp}.{body}"))>`, `content-type: application/json`, `user-agent: Vintem-Webhooks/1`. Body = the Kafka event payload verbatim.
- Fan-out: `@KafkaListener` group `payments-webhooks`, `auto-offset-reset=earliest`,
  `autoStartup=${vintem.payments.webhooks.listener.enabled:true}`. Inserts `webhook_delivery` per enabled endpoint of
  `payload.payment.merchantId` with `ON CONFLICT (endpoint_id, event_id) DO NOTHING`. Error handler: unlimited 1 s retries,
  except unparseable payloads (logged, skipped).
- `webhook_delivery(id, endpoint_id, merchant_id, event_id, event_type, payload JSONB, status PENDING|SUCCEEDED|FAILED, attempts, next_attempt_at, last_response_status, last_error, created_at, completed_at, UNIQUE(endpoint_id, event_id))`.
  `webhook_attempt(id BIGSERIAL, delivery_id, attempted_at, response_status, error, duration_ms)`.
- Dispatcher every 1 s: claim ≤ 20 due rows in one statement (`UPDATE … SET next_attempt_at = now + 30 s lease, attempts = attempts + 1 WHERE id IN (SELECT … FOR UPDATE SKIP LOCKED) RETURNING …`), send outside the transaction (connect 2 s, request 5 s), record the attempt. 2xx → SUCCEEDED. Otherwise attempts ≥ `max-attempts` (8) → FAILED, else `next_attempt_at = now + backoff`.
- Backoff: `min(max-delay 1h, base-delay 15s × 2^(attempt−1))` × jitter in [0.8, 1.2).
- `GET /webhook-deliveries?endpointId=&status=&limit=` (newest first), `GET /webhook-deliveries/{id}` (with `attempts`), `POST /webhook-deliveries/{id}/retry` (only FAILED → PENDING, attempts 0, due now; 202; else 409 `invalid-state`).

---

## File structure (new, under `services/payments/src/main/java/dev/vintem/payments/`)

- `merchant/` — `Merchant`, `MerchantRepository`, `ApiKeys` (generate + hash), `ApiKeyRepository`, `AdminController`, `ApiKeyController`, `ApiKeyAuthFilter`, `CurrentMerchant` (request attribute name + accessor).
- `risk/` — `RiskRule`, `RiskContext`, `RiskSignal`, `RiskAssessment`, `RiskEngine`, `RiskProperties`, `CardFingerprint`, rules `HighAmountRule`, `CardVelocityRule`, `RepeatedDeclinesRule`, `BlockedCardRule`, `BlockedCardRepository`, `BlockedCardController`.
- `webhook/` — `WebhookEndpoint(Repository|Controller)`, `WebhookSignature`, `WebhookFanout`, `WebhookEventListener`, `WebhookDelivery(Repository)`, `WebhookDispatcher`, `WebhookSender`, `WebhookBackoff`, `WebhookProperties`, `WebhookDeliveryController`.
- `db/payments/V2__merchants_and_api_keys.sql`, `V3__risk.sql`, `V4__webhooks.sql`; `db/payments-seed/R__sandbox_merchant.sql`.
- Tests mirror the packages; `webhook/TestReceiver` (JDK HttpServer, records requests, scripted status codes).

## Tasks

### Task 1: Merchants, API keys, admin API, seed

**Files:** `V2__merchants_and_api_keys.sql`, `R__sandbox_merchant.sql`, `merchant/*` (except filter), test `merchant/AdminApiTest`, `merchant/ApiKeysTest`.

**Interfaces — produces:** `ApiKeys.generate(): String`, `ApiKeys.hash(String): String`, `ApiKeys.looksValid(String): boolean`;
`MerchantRepository.findByApiKeyHash(String): Optional<Merchant>`; `record Merchant(UUID id, String name, UUID ledgerAccountId, Instant createdAt)`.

- [ ] V2 migration: tables above; `payment.merchant_id` backfilled by inserting one merchant per distinct `merchant_account_id` (name `Merchant <account id>`), then `NOT NULL` + FK + index `(merchant_id, created_at DESC, id DESC)`; `idempotency_record` gets `merchant_id` backfilled from the payment in `response_body->>'id'` or via `operation_id`, leftovers deleted, PK → `(merchant_id, key)`.
- [ ] Seed migration: sample merchant `ON CONFLICT (ledger_account_id) DO NOTHING`, key row hashed in SQL (`encode(sha256(convert_to(key,'UTF8')),'hex')`), attached to whichever merchant owns ledger account `…0007`.
- [ ] Failing tests: `ApiKeysTest` — generated key matches `vk_test_[A-Za-z0-9]{32}`, two keys differ, `hash` is 64 hex chars and stable. `AdminApiTest` — wrong/missing token → 401 `unauthenticated`; valid → 201 with `apiKey.key` and DB holds only the hash; same ledger account twice → 409 `merchant-exists`; ASSET account → 422 `merchant-account-invalid`; admin token blank (separate `@SpringBootTest` property) → 404.
- [ ] Implement; tests pass; commit `feat(payments): merchants, API keys and admin API`.

### Task 2: API key authentication and tenant scoping

**Files:** `merchant/ApiKeyAuthFilter`, `merchant/CurrentMerchant`, `PaymentController`, `PaymentService`, `PaymentRepository`, `IdempotencyStore`, request/response records, `ProblemHandler`; tests `PaymentsApi`, `PaymentsTestBase`, all P2 API tests, new `merchant/AuthenticationTest`, `payment/TenantIsolationTest`, `payment/PaymentListApiTest`.

**Interfaces — produces:** `CurrentMerchant.ATTRIBUTE`; controller parameter `@RequestAttribute(CurrentMerchant.ATTRIBUTE) Merchant merchant`;
`IdempotencyStore.claim(UUID merchantId, String key, String hash)` (and `complete/find` take `merchantId`); `PaymentService` methods take `Merchant` first.
Test helpers: `PaymentsApi.SAMPLE_KEY`, `new PaymentsApi(http)` (sample key) and `new PaymentsApi(http, apiKey)`; `TestMerchants.create(TestRestTemplate)` → `TestMerchant(UUID id, UUID ledgerAccountId, String apiKey)` (creates a ledger LIABILITY account through the ledger API, then the merchant through the admin API; admin token `test-admin-token` set in `PaymentsTestBase`, which also adds `classpath:db/payments-seed` to Flyway locations).

- [ ] Failing tests: `AuthenticationTest` — no header, `Bearer junk`, revoked key (revoke via SQL) → 401 with `WWW-Authenticate`; `/sandbox/pix/{txid}/pay` and `/actuator/health` need no key. `TenantIsolationTest` — B GETs/captures/refunds A's payment → 404; B reuses A's Idempotency-Key with an identical body → 201 new payment owned by B. `PaymentListApiTest` — 3 payments newest first, `limit=2` → `hasMore=true`, `startingAfter` returns the rest, other merchant's payments absent, `limit=0`/`101` → 422.
- [ ] Update P2 tests to the new request shape (`MERCHANT` stays the ledger account id for balance checks).
- [ ] Implement; full payments suite passes; commit `feat(payments): API key authentication and per-merchant payments`.

### Task 3: API key management

**Files:** `merchant/ApiKeyController`, `ApiKeyRepository`; test `merchant/ApiKeyApiTest`.

- [ ] Failing tests: `POST /api-keys {label}` → 201 with `key`; the new key works; `GET /api-keys` lists `{id,label,hint,createdAt,lastUsedAt,revokedAt}` and never `key`/hash; `DELETE /api-keys/{id}` → 204 and that key then gets 401; deleting the only active key → 409 `last-api-key`; another merchant's key id → 404 `api-key-not-found`. `lastUsedAt` set after a request.
- [ ] Implement (`last_used_at` updated at most once a minute per key); commit `feat(payments): API key management endpoints`.

### Task 4: Antifraud engine on card payments

**Files:** `V3__risk.sql`, `risk/*` except blocklist API, `PaymentService.createCard`, `Payment`, `PaymentResponse`, `PaymentRepository`; tests `risk/RiskEngineTest` (unit), `risk/CardFingerprintTest`, `payment/CardRiskApiTest`.

**Interfaces — produces:** `interface RiskRule { Optional<RiskSignal> evaluate(RiskContext context); }`;
`record RiskContext(UUID merchantId, long amountMinor, String cardFingerprint, Instant now)`;
`record RiskSignal(String rule, int score, String reason)`; `record RiskAssessment(int score, List<RiskSignal> signals) { boolean declined(int threshold) }`;
`RiskEngine.assess(RiskContext): RiskAssessment`; `CardFingerprint.of(String pan): String`; `BlockedCardRepository.isBlocked(UUID merchantId, String fingerprint)`.

- [ ] V3: `payment.card_fingerprint TEXT`, `risk_score INT`, `risk_signals JSONB`, index `(card_fingerprint, created_at)`; `blocked_card` table.
- [ ] Failing tests: `RiskEngineTest` sums signals from stub rules and declines at exactly 100; `CardFingerprintTest` stable, differs per PAN, never contains the PAN. `CardRiskApiTest` — amount 500000 → AUTHORIZED with `risk.score=40`, signal `high_amount`; 6th payment with the same card in 10 min → `card_velocity` 60 (still authorized); the same `…0051` card declined 3× by the processor → the 4th attempt is `risk_declined`, `payment.declined` event, processor reason absent; after advancing `MutableClock` 61 min the decline window clears; Pix response has `risk: null`; fingerprint column set, PAN absent from row.
- [ ] Implement rules as `@Component`s; `RiskProperties` `@ConfigurationProperties("vintem.payments.risk")` with the defaults above; commit `feat(payments): rules-based antifraud for card payments`.

### Task 5: Card blocklist API

**Files:** `risk/BlockedCardController`, `BlockedCardRepository`; test `risk/BlockedCardApiTest`.

- [ ] Failing tests: block via a payment id → 201 `{id, cardLast4, reason, createdAt}`, repeat → 200 same id; next payment with that card → `DECLINED` / `risk_declined`, signal `blocked_card`; another merchant is unaffected; Pix payment id → 422 `validation`; other merchant's payment → 404; `DELETE` → 204 and the card is authorized again; list shows entries newest first.
- [ ] Implement; commit `feat(payments): merchant card blocklist`.

### Task 6: Webhook endpoints and signatures

**Files:** `V4__webhooks.sql` (all three webhook tables), `webhook/WebhookEndpoint*`, `WebhookSignature`; tests `webhook/WebhookSignatureTest`, `webhook/WebhookEndpointApiTest`.

**Interfaces — produces:** `WebhookSignature.newSecret(): String`, `sign(String secret, String id, long timestamp, String body): String` (returns `v1,<b64>`),
`verify(String secret, String id, String timestamp, String signatureHeader, String body, Instant now): boolean` (5-minute tolerance, accepts any of space-separated signatures, constant-time compare).

- [ ] Failing tests: sign/verify round trip; tampered body, wrong secret, timestamp 6 min old → false; known vector: secret `whsec_MfKQ9r8GKYqrTwjUPD8ILPZIo2LaLaSw`, id `msg_p5jXN8AQM9LWM0D4loKWxJek`, timestamp `1614265330`, body `{"test": 2432232314}` → `v1,g0hM9SsE+OTPJTGt/tmIKtSyZlE3uFJELVlNIOLJ1OE=` (Standard Webhooks reference vector). Endpoint API: create → 201 with `secret` starting `whsec_`; list omits secret; `ftp://x`, `not a url`, `https://user:pw@host` → 422; 6th endpoint → 409 `endpoint-limit`; delete → 204 and gone from list; other merchant's endpoint → 404 `endpoint-not-found`.
- [ ] Implement; commit `feat(payments): webhook endpoints with Standard Webhooks signatures`.

### Task 7: Fan-out from Kafka

**Files:** `webhook/WebhookFanout`, `WebhookEventListener`, `WebhookDeliveryRepository`, Kafka consumer config in `payments.yml`; tests `webhook/WebhookFanoutTest`, `webhook/WebhookKafkaTest`.

**Interfaces — produces:** `WebhookFanout.accept(String payload): int` (rows inserted); `WebhookDeliveryRepository.claimDue(Instant now, Duration lease, int limit): List<WebhookDelivery>`.

- [ ] Failing tests: `WebhookFanoutTest` (listener off) — a merchant with 2 endpoints and 1 disabled: one event → 2 rows; same payload again → 0 new rows; an event of another merchant → no rows for this one. `WebhookKafkaTest` (own context, listener on) — create a payment, run `OutboxRelay.publishBatch()`, await (≤ 15 s, polling) one PENDING delivery with `event_type = payment.authorized`.
- [ ] Implement; `PaymentsTestBase` sets `vintem.payments.webhooks.listener.enabled=false`; commit `feat(payments): fan out payment events to webhook deliveries`.

### Task 8: Dispatcher with retries and backoff

**Files:** `webhook/WebhookDispatcher`, `WebhookSender`, `WebhookBackoff`, `WebhookProperties`; tests `webhook/WebhookBackoffTest`, `webhook/WebhookDispatchTest`, `webhook/TestReceiver`.

**Interfaces — produces:** `WebhookBackoff.delayAfter(int attempt, double jitter): Duration`; `WebhookDispatcher.dispatchDue(): int` (attempts made).

- [ ] Failing tests: `WebhookBackoffTest` — attempt 1 jitter 1.0 → 15 s, attempt 3 → 60 s, attempt 20 → 1 h, jitter 0.8/1.2 bounds. `WebhookDispatchTest` — receiver 200: one request with valid signature (verified with `WebhookSignature.verify`), `webhook-id` = event id, body = payload, delivery SUCCEEDED, one attempt row. Receiver 500 then 200: first dispatch → PENDING, attempts 1, `next_attempt_at` within 12–18 s; dispatch again without moving the clock → no request; advance clock 20 s → SUCCEEDED, 2 attempt rows. Receiver always 500 and `max-attempts` 3 → FAILED after the 3rd attempt with `last_response_status=500`. Receiver unreachable (closed port) → attempt with `error`, no status. Two threads calling `dispatchDue()` together on 10 due deliveries → receiver sees exactly 10 requests.
- [ ] Implement (`@Scheduled(fixedDelayString = "${vintem.payments.webhooks.interval:1s}")`, sender uses JDK `HttpClient`, response body not stored); commit `feat(payments): webhook dispatcher with leases, retries and backoff`.

### Task 9: Delivery log API

**Files:** `webhook/WebhookDeliveryController`; test `webhook/WebhookDeliveryApiTest`.

- [ ] Failing tests: list newest first, filters `endpointId` and `status`; detail includes `attempts` in order; retry of FAILED → 202, PENDING, next dispatch sends it; retry of SUCCEEDED → 409 `invalid-state`; other merchant's delivery → 404 `delivery-not-found`.
- [ ] Implement; commit `feat(payments): webhook delivery log and manual retry`.

### Task 10: Compose, docs, walkthrough

**Files:** `compose.yaml`, `payments.yml`, `docs/adr/0006-merchants-and-api-keys.md`, `0007-webhooks.md`, `0008-antifraud-rules.md`, `README.md`, `docs/how-it-works.pt-BR.md`.

- [ ] Compose: `PAYMENTS_ADMIN_TOKEN: sandbox-admin-token`, `SPRING_FLYWAY_LOCATIONS: classpath:db/payments,classpath:db/payments-seed`, payments `extra_hosts: host.docker.internal:host-gateway` so a receiver on the host can be targeted.
- [ ] README: auth, sample key, curl walkthrough (create payment, list, register webhook to a host receiver, see deliveries and retries, block a card); how-it-works PT section per feature.
- [ ] `./gradlew build` green; `docker compose up --build -d`, run the walkthrough with curl (receiver: `python3` one-liner HTTP server that answers 200 to POST, documented in README), `docker compose down`.
- [ ] Commit `docs: P3 ADRs, README and study guide; compose wiring`.
