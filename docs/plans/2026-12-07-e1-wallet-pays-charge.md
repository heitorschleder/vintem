# E1 — The wallet pays a merchant's Pix charge — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A Vintém wallet holder pastes the BR Code of a merchant's Pix charge (as Balaio's checkout shows it), sees "Pay <merchant>" with the fixed amount, and pays it: one ledger entry debits the holder's wallet and credits the merchant, and the charge becomes PAID through the same operation path the sandbox bank uses, so `payment.captured` webhooks fire.

**Architecture:** Payments stays the owner of the charge and of the money movement. A PIX_SETTLEMENT operation gets an optional payer (`payer_account_id`, `payer_reference`): when set, the ledger entry debits that wallet instead of the Pix clearing account. Payments exposes a small service-to-service API, `/wallet-rail/...`, guarded by a shared token, that the wallet calls. The wallet keeps a `pix_charge_payment` row per holder request (Idempotency-Key, lease, resumer), the same pattern as `pix_transfer` (ADR 0011).

**Tech Stack:** Java 21, Spring Boot 3.5, JdbcClient, Flyway, Postgres 16, Testcontainers; Flutter (urdume kit) for the app.

**Spec:** `docs/superpowers/plans/2026-11-29-roadmap-backlog.md`, item E1 (control repo).

## Global Constraints

- Money moves only through the ledger; every movement is one journal entry with an idempotency key (ADR 0003/0004).
- One ledger entry per wallet payment: DEBIT payer wallet, CREDIT merchant account, key `payments:<operationId>`.
- Amount is fixed by the charge (payments' `amount_minor`), never by the client.
- Idempotent per holder `Idempotency-Key` (wallet), and per `payerReference` (payments).
- Two pays of one charge → exactly one debit.
- Charges paid by `POST /sandbox/pix/{txid}/pay` keep today's behaviour.
- Public text in English; `docs/how-it-works.pt-BR.md` in Portuguese. Every commit ends with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.
- Ports stay on 127.0.0.1 (ADR 0012). The wallet-rail token is a sandbox default in compose, not a GitHub secret.

## Review Focus

1. Holder pays a charge that another holder (or the sandbox bank) is paying at the same moment → the second gets `409`, nothing is debited twice. Test: payments `WalletRailConcurrencyTest`, and `chargeBeingPaidByOtherPayerIs409`.
2. Holder with too little balance → `422 insufficient-balance`, charge stays PENDING and payable by someone else, wallet key released. Test: `insufficientBalanceLeavesTheChargePayable` (payments) and `insufficientBalanceFailsAndReleasesTheKey` (wallet).
3. Payments down mid-pay → wallet answers `503 payments-unavailable` with `Retry-After`, row stays PENDING, retry with the same key or the resumer finishes it without a second debit. Test: `paymentsOutageLeavesItPendingAndRetryFinishes`.
4. Expired charge pasted → read shows it as expired-unpayable (`422 pix-charge-expired` on pay), app shows a clear message. Test: `expiredChargeIs422` (both sides) and app `confirm_charge_test` expired case.
5. Holder pays the same charge twice with two different keys (taps "Pay" again after going back) → second is `409 charge-already-paid`, one debit. Test: `secondPayWithAnotherKeyIs409`.

---

### Task 1: Payments — settlement operations with a payer, ledger entry id kept

**Files:**
- Create: `services/payments/src/main/resources/db/payments/V11__settlement_payer.sql`
- Modify: `services/payments/.../payment/PaymentOperation.java`, `OperationRepository.java`, `OperationCompleter.java`, `ledger/LedgerClient.java`
- Test: existing payments suite (behaviour unchanged when no payer)

**Interfaces:**
- Produces: `PaymentOperation(UUID id, UUID paymentId, Type type, long amountMinor, Status status, UUID payerAccountId, String payerReference, UUID ledgerEntryId)`; `OperationRepository.insertPending(UUID paymentId, Type type, long amountMinor, Instant now, UUID payerAccountId, String payerReference)` (old 4-arg overload delegates with nulls); `Optional<PaymentOperation> settlementOf(UUID paymentId)` (the SUCCEEDED PIX_SETTLEMENT); `UUID LedgerClient.post(...)` returns the journal entry id (`id` of the ledger's response body).

- [ ] V11 adds to `payment_operation`: `payer_account_id UUID`, `payer_reference TEXT`, `ledger_entry_id UUID`, with a CHECK that payer columns are both null or both set, and a partial unique index on `(payment_id, payer_reference)` is NOT added (a failed attempt may be retried under the same reference).
- [ ] `OperationCompleter.postings`: for `PIX_SETTLEMENT` with `payerAccountId != null`, the debit side is the payer account instead of `pixClearingAccount`. `describe`: with a payer, `"Pix payment for payment <id>"`. `apply(operationId, entryId)` stores `ledger_entry_id` when finishing.
- [ ] When the ledger refuses a payer's settlement for balance, `fail(...)` with `insufficient-balance` and rethrow `PaymentException.payerInsufficientBalance()` (same slug `insufficient-balance`, 422, detail "the payer's wallet balance does not cover this charge").
- [ ] Run `./gradlew :services:payments:test` → all green. Commit.

### Task 2: Payments — wallet-rail API

**Files:**
- Create: `services/payments/.../pix/WalletRailController.java`, `pix/WalletRailProperties.java` (`vintem.payments.wallet-rail.token`, env `PAYMENTS_WALLET_RAIL_TOKEN`, default empty = API off → 404)
- Modify: `PaymentService.java` (new `chargeByTxid`, `payPixFromWallet`; `payPix` refuses another payer's pending op), `PaymentException.java` (`chargePaymentInProgress(UUID)` 409 `charge-payment-in-progress`, `chargeAlreadyPaid(UUID)` 409 `charge-already-paid`), `MerchantRepository.java` (`Optional<Merchant> findById(UUID)`), `ApiKeyAuthFilter.shouldNotFilter` (`/wallet-rail/`), `payments.yml`
- Test: `services/payments/src/test/.../pix/WalletRailApiTest.java`, `pix/WalletRailConcurrencyTest.java`, `pix/WalletRailDisabledTest.java`

**Interfaces:**
- `GET /wallet-rail/pix/charges/{txid}` (header `X-Wallet-Rail-Token`) → 200 `{paymentId, txid, merchantName, amountMinor, currency, status, expiresAt}` (status via `statusAt(now)`); 404 `payment-not-found`.
- `POST /wallet-rail/pix/charges/{txid}/payments` body `{payerAccountId: UUID, payerReference: string ≤100}` → 200 `{paymentId, txid, merchantName, amountMinor, currency, status: "PAID", ledgerEntryId}`.
  Rules, under the payment row lock: pending op with the same reference → resume it; pending op of another payer (or sandbox) → 409 `charge-payment-in-progress`; PAID and settlement reference equal → replay (same body); PAID otherwise → 409 `charge-already-paid`; expired → 422 `pix-charge-expired`; other status → 409 `invalid-state`; the payer account equal to the merchant account → 422 `validation`. If after `completer.complete` the op is still PENDING (another completer holds the lease) → 409 `charge-payment-in-progress`.
- Missing or wrong token → 401 `unauthenticated`; constant-time compare as `AdminController`. Both endpoints `@Hidden` from OpenAPI (not a merchant API; the committed `docs/openapi/payments.json` must not change).
- `POST /sandbox/pix/{txid}/pay` on a charge whose pending op has a payer → 409 `charge-payment-in-progress`.

- [ ] Write `WalletRailApiTest` (extends `PaymentsTestBase`, a test-created wallet LIABILITY account funded from sandbox cash `00000000-0000-4000-8000-000000000001`): `readsAChargeByTxid`, `payDebitsThePayerAndCreditsTheMerchantOnce` (balances, one ledger entry, payment PAID, outbox has `payment.captured`), `replaySameReferenceReturnsTheSameResult`, `secondPayWithAnotherReferenceIs409`, `insufficientBalanceLeavesTheChargePayable` (then the sandbox bank pays it), `expiredChargeIs422`, `missingOrWrongTokenIs401`, `sandboxPayOfAChargeBeingPaidByAWalletIs409` (seed a pending op with a payer via SQL). `WalletRailDisabledTest`: no token configured → 404. Run → fail.
- [ ] Implement. Run tests → pass; run `OpenApiDriftTest` → unchanged.
- [ ] `WalletRailConcurrencyTest`: 8 threads, 8 references, 8 funded payers, one charge → exactly one 200, others 409, merchant credited once, exactly one payer debited. Run → pass.
- [ ] Commit.

### Task 3: Wallet — payments client and reading a charge code

**Files:**
- Create: `services/wallet/.../payments/PaymentsClient.java`, `payments/PaymentsProperties.java` (`vintem.wallet.payments.base-url` env `PAYMENTS_BASE_URL` default `http://localhost:8411`, `token` env `WALLET_RAIL_TOKEN`, `pix-key` default `7d9f0335-8dcc-4054-9bf9-0dbd61d36906`), `payments/PaymentsUnavailableException.java`, `payments/PaymentsRejectedException.java`
- Modify: `pix/PixCodeController.java`, `error/WalletException.java` (`chargeNotFound`, `chargeExpired`, `chargeAlreadyPaid`, `chargePaymentInProgress`, `chargeNotPayable(status)`, `paymentsUnavailable` mapped like `ledger-unavailable` with `Retry-After: 2`), `wallet.yml`, `ProblemHandler`
- Test: `services/wallet/src/test/.../StubPayments.java` (JDK `HttpServer`, per-txid charge table; a successful pay posts a real ledger entry DEBIT payer / CREDIT a test merchant account with key `stub:<reference>`, returns its entry id; can be told to answer 503 or a given problem); `pix/PixCodeApiTest` (charge cases)

**Interfaces:**
- `PaymentsClient.charge(String txid) → Charge(UUID paymentId, String txid, String merchantName, long amountMinor, String status, Instant expiresAt)`; `PaymentsClient.pay(String txid, UUID payerAccountId, String payerReference) → Paid(UUID paymentId, String merchantName, long amountMinor, UUID ledgerEntryId)`. 4xx problems become `WalletException` by slug (`payment-not-found`→`charge-not-found` 404, `pix-charge-expired`→`charge-expired` 422, `charge-already-paid` 409, `charge-payment-in-progress` 409, `insufficient-balance` 422); other 4xx → `PaymentsRejectedException`; IO/5xx → `PaymentsUnavailableException`.
- `POST /pix/codes/read` response becomes `{kind: "TRANSFER"|"CHARGE", key, amountMinor, recipient (TRANSFER only), charge: {txid, merchantName, amountMinor, status, expiresAt} (CHARGE only)}`. A code whose normalized key equals `pix-key` is a charge: its txid is looked up at payments; amount from payments. A charge not PENDING → still 200 with its status (the app explains it); limit check does not apply to charges (the merchant set the amount; the pay step still applies `max-transfer-minor`).

- [ ] Tests: `readsAMerchantChargeCode` (kind CHARGE, merchant name and amount from payments), `chargeCodeUnknownAtPaymentsIs404ChargeNotFound`, `chargeCodeWhilePaymentsIsDownIs503`, existing holder-code tests assert `kind: TRANSFER`. Run → fail. Implement → pass. Commit.

### Task 4: Wallet — paying a charge

**Files:**
- Create: `db/wallet/V5__charge_payment.sql`, `pix/ChargePayment.java`, `pix/ChargePaymentRepository.java`, `pix/ChargePaymentService.java`, `pix/ChargePaymentController.java`, `pix/PendingChargePaymentResumer.java`
- Modify: `statement/StatementController.java`, `statement/StatementLine.java` (`Kind.CHARGE_PAID`), `PendingTransferResumer` untouched
- Test: `pix/ChargePaymentApiTest.java`, `pix/ChargePaymentOutageTest.java`, `pix/ChargePaymentConcurrencyTest.java`, `statement/StatementApiTest` (charge line)

**Interfaces:**
- Table `pix_charge_payment(id, holder_id, idempotency_key, request_hash, txid, payment_id, merchant_name, amount_minor, status PENDING|COMPLETED|FAILED, failure_reason, ledger_entry_id UNIQUE, lease_until, created_at, completed_at)`; unique `(holder_id, idempotency_key) WHERE status <> 'FAILED'`; pending index.
- `POST /pix/charge-payments` header `Idempotency-Key`, body `{copyPaste}` → 201 (200 + `Idempotent-Replayed: true` on replay) `{id, status, txid, paymentId, merchantName, amountMinor, currency, createdAt, completedAt}`; `GET /pix/charge-payments/{id}` (own only, else 404).
- Flow: parse code (must be a charge code, else 422 `validation` "this code pays a person; use /pix/transfers"); `charge(txid)` for merchant name/amount (limit check `max-transfer-minor`, non-PENDING → mapped error, nothing reserved); reserve PENDING row (request hash over txid); lease 30 s; `pay(txid, holder.ledgerAccountId(), "wallet:charge-payment:<id>")`; COMPLETED with entry id. Business 4xx → FAILED with slug and rethrow (key released). `PaymentsRejectedException` → FAILED `payments-rejected`, 422 `charge-payment-rejected`. Unavailable → release lease, 503. Concurrent same key waits ≤10 s like transfers.
- Resumer finishes PENDING rows older than 10 s.
- Statement: line whose entry id matches a COMPLETED charge payment → `kind CHARGE_PAID`, title `"Pix payment"`, counterparty = merchant name.

- [ ] Tests (with `StubPayments`): `payingAChargeDebitsTheHolder` (201, COMPLETED, balance down by the charge amount, GET returns it), `replaySameKeyReturnsTheSamePayment` (one debit), `secondPayWithAnotherKeyIs409`, `insufficientBalanceFailsAndReleasesTheKey`, `expiredChargeIs422`, `personCodeIs422`, `aboveTheLimitIs422`, `otherHoldersPaymentIs404`; outage: `paymentsOutageLeavesItPendingAndRetryFinishes`, `resumerFinishesAPendingPayment`; concurrency: same key from 2 threads → one stub pay call, both see the same id; statement: `chargePaymentIsNamedInTheStatement`. Run → fail. Implement → pass. Full wallet suite green. Commit.

### Task 5: Compose, ADR, docs

- [ ] `compose.yaml`: payments gets `PAYMENTS_WALLET_RAIL_TOKEN: ${WALLET_RAIL_TOKEN:-sandbox-wallet-rail-token}`; wallet gets `PAYMENTS_BASE_URL: http://payments:8080`, `WALLET_RAIL_TOKEN: ${WALLET_RAIL_TOKEN:-sandbox-wallet-rail-token}` and `depends_on: payments` (healthy).
- [ ] `docs/adr/0019-wallet-pays-merchant-charges.md` (options: wallet posts the entry itself and tells payments / payments pulls from wallet / payer on the settlement operation — chosen; token over network trust; why the rail is hidden from the OpenAPI document). ADR 0011 consequence line updated to point to 0019. README: wallet section + "Pay a merchant's charge from the wallet" curl walkthrough; `how-it-works.pt-BR.md` section.
- [ ] `docker compose up -d --build`, then by hand: create a charge with the sample API key, sign in as Ana, `POST /pix/codes/read`, `POST /pix/charge-payments`, check payment PAID and Ana's balance. Commit.

### Task 6: App — pay a charge

**Files:**
- Modify: `apps/mobile/lib/api/models.dart` (`CodeRead.kind`, nullable `recipient`, `ChargeInfo`, `ChargePayment`, statement kind doc), `api/wallet_api.dart` (`payCharge({copyPaste, idempotencyKey}) → ChargePayment`), `screens/send_screen.dart` (charge → `ConfirmChargeScreen`), `widgets/statement_list.dart` (icon for `CHARGE_PAID`: `LucideIcons.store`)
- Create: `screens/confirm_charge_screen.dart` (merchant avatar/name, fixed amount, "Sandbox" label, primary `Pay <merchant>`; one idempotency key per screen; errors: insufficient balance, expired, already paid, in progress, offline/503 retry), receipt reuses `receipt_screen.dart` pattern (`ChargeReceiptScreen` or a parameterised receipt)
- Test: `test/screens/confirm_charge_test.dart`, `test/wallet_api_test.dart` (payCharge, read kind CHARGE), `test/fake_gateway.dart`

- [ ] Widget tests: shows merchant and amount; pays and shows receipt; retry after offline reuses the same key; insufficient balance message; expired charge shows a disabled state with explanation. `fvm flutter test` → pass; `fvm flutter analyze` clean.
- [ ] Screenshots at 390 and 1440 px (web build) of send → confirm charge → receipt; inspect. Commit.

### Task 7: Review and PR

- [ ] Full suite (README "Tests"), §10 self-review, superpowers:requesting-code-review, fix findings, PR `[E1] ...` with this plan under `docs/plans/`.
