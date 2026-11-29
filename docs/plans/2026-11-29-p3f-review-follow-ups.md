# P3F — vintem#3 Review Follow-ups Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Fix three small defects found in the vintem#3 review: webhook claim order, unreadable connection-failure errors, and a card idempotency fingerprint that ignores the card number.

**Architecture:** All changes are in `services/payments`. Webhook claim becomes a CTE so `RETURNING` rows can be re-sorted; the sender formats connection failures itself; the card request's fingerprint view carries the HMAC card fingerprint already computed for risk.

**Tech Stack:** Java 21, Spring Boot 3, JdbcClient, Postgres 16, JUnit 5 + Testcontainers.

**Spec:** backlog item P3F in `docs/superpowers/plans/2026-11-29-roadmap-backlog.md` (owner-written, three numbered items).

## Global Constraints

- Every commit ends with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.
- Public text (code, ADRs, commits) in English. `docs/DESIGN-RULES.md` §10 self-review before PR.
- Card numbers never stored or logged; only last4 and the HMAC fingerprint.

## Review Focus

1. Two deliveries with the same `next_attempt_at` (same fanout millisecond) → order still deterministic: tie-break on `created_at`, then `id`. Covered by the ORDER BY; no extra test (UUID tie-break is arbitrary but stable).
2. Exception with a null message (e.g. `ConnectException` thrown without one) → stored error is `connection failed: ConnectException`, no `: null`. Task 2 test asserts the absence of `null`.
3. Non-connection `ExecutionException` causes (e.g. `IOException` from a reset) → still readable: same `<SimpleName>: <message>` format. Task 2 formats every cause the same way.
4. Idempotency records written before deploy hash the old view → a retry of an in-flight key across the deploy gets `409`. Sandbox only; documented in the PR, no migration.
5. Replay of the same card with the same key must still replay (not 409) → Task 3 test.

---

### Task 1: Webhook claim returns oldest-first

**Files:**
- Modify: `services/payments/src/main/java/dev/vintem/payments/webhook/WebhookDeliveryRepository.java` (`claimDue`)
- Modify: `docs/adr/0007-webhooks.md` (Consequences: ordering)
- Test: `services/payments/src/test/java/dev/vintem/payments/webhook/WebhookDispatchTest.java`

- [ ] **Step 1: Failing test** `aBatchIsSentOldestFirst`: one endpoint; authorize a payment, fan out its `payment.authorized`; capture it (`POST /payments/{id}/capture`), fan out `payment.captured`. Then rewrite the older row (`UPDATE webhook_delivery SET payload = payload WHERE event_id = :authorized`) so its heap tuple sits after the newer one (physical order ≠ age). `dispatcher.dispatchDue()` → 2; `receiver.requests()` `type` fields in body equal `["payment.authorized", "payment.captured"]`.
- [ ] **Step 2: Run** `./gradlew :services:payments:test --tests '*WebhookDispatchTest.aBatchIsSentOldestFirst'` → FAIL (order reversed).
- [ ] **Step 3: Implement** `claimDue`: `WITH claimed AS (UPDATE … RETURNING d.id, d.event_id, d.payload::text, d.attempts, d.next_attempt_at AS due_at, d.created_at, e.url, e.secret) SELECT … FROM claimed ORDER BY due_at, created_at, id`. `RETURNING` sees the new `next_attempt_at` (the lease), so return the old value: select it in the locking subquery and join, or use `d.next_attempt_at` from a `FROM (SELECT id, next_attempt_at … FOR UPDATE SKIP LOCKED) due` join. Javadoc: "oldest-first within the batch".
- [ ] **Step 4: Run** the test and the whole `WebhookDispatchTest` → PASS.
- [ ] **Step 5: ADR 0007** — replace "No ordering guarantee between deliveries" with: each batch is sent oldest-first (`next_attempt_at`, then `created_at`), so events queued together reach a healthy endpoint in order; retries, concurrent dispatchers and batch boundaries still reorder, so there is no global guarantee and receivers use `payment.status`/`updatedAt`.
- [ ] **Step 6: Commit** `fix(payments): send each webhook batch oldest-first`.

### Task 2: Readable connection-failure errors

**Files:**
- Modify: `services/payments/src/main/java/dev/vintem/payments/webhook/WebhookSender.java` (`ExecutionException` branch)
- Test: `WebhookDispatchTest.anUnreachableReceiverIsAnAttemptWithAnError`

- [ ] **Step 1: Tighten test**: attempt error and `last_error` both `startsWith("connection failed: ConnectException")` and `doesNotContain("java.net")` and `doesNotContain("null")`.
- [ ] **Step 2: Run** → FAIL (stored `java.net.ConnectException`).
- [ ] **Step 3: Implement** `static String describe(Throwable cause)` in `WebhookSender`: `ConnectException` → `"connection failed: ConnectException"`; any other → `cause.getClass().getSimpleName()`; append `": " + message` when message is non-null and non-blank.
- [ ] **Step 4: Run** `WebhookDispatchTest` → PASS.
- [ ] **Step 5: Commit** `fix(payments): readable webhook connection errors`.

### Task 3: Card fingerprint in the idempotency hash

**Files:**
- Modify: `services/payments/src/main/java/dev/vintem/payments/payment/CreateCardPaymentRequest.java` (`fingerprintView`)
- Modify: `services/payments/src/main/java/dev/vintem/payments/payment/PaymentService.java` (`createCard`)
- Test: `services/payments/src/test/java/dev/vintem/payments/payment/CardPaymentApiTest.java`

**Interfaces:** `Object fingerprintView(String cardFingerprint)` — returns `record FingerprintView(long amountMinor, String currency, String description, CardDetails card, String cardFingerprint)` with the masked card as today.

- [ ] **Step 1: Failing test** `sameKeyWithAnotherCardSharingLast4IsAConflict`: key K; POST card `SandboxCards.APPROVED` → 201; POST same K with `SandboxCards.fresh(SandboxCards.APPROVED)` (same last4/expiry/holder, other PAN) → 409 `idempotency-conflict`; POST same K with `APPROVED` again → 201 + `Idempotent-Replayed: true`.
- [ ] **Step 2: Run** → FAIL (second call replays 201).
- [ ] **Step 3: Implement**: in `createCard`, compute `cardFingerprint.of(card.number())` before the hash and reuse it inside the lambda; pass it to `fingerprintView`.
- [ ] **Step 4: Run** `CardPaymentApiTest` and the full suite `./gradlew build` → PASS.
- [ ] **Step 5: Commit** `fix(payments): card idempotency hash includes the card fingerprint`.
