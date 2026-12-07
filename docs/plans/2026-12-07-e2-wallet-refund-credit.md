# E2: a refund of a wallet-paid charge credits that wallet — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** When a merchant refunds a Pix charge that a holder paid from their Vintém wallet (E1), the money goes back to that wallet in one ledger entry, and the holder's statement shows "Refund from <merchant>". Charges paid by the sandbox bank, and card payments, keep crediting the clearing accounts.

**Architecture:** Payments already records the payer on a wallet-paid `PIX_SETTLEMENT` (`payer_account_id`, ADR 0019). When a refund is reserved (payment row locked), payments copies the settlement's `payer_account_id` onto the `REFUND` operation; `OperationCompleter.postings()` already uses `payerAccountId` as the non-merchant side, so the entry becomes DEBIT merchant / CREDIT payer wallet. The refund carries no `payer_reference` (that field identifies a payment attempt, and the rail's resume logic keys on it). The ledger description of that entry is `Refund from <merchant name>`; the wallet statement already shows unknown ledger entries as `OTHER` lines titled with the description, direction IN, so the wallet and the app need no code change. The wallet's live balance comes from the ledger, so it is restored by the same entry.

**Tech Stack:** Java 21, Spring Boot 3, JdbcClient, Flyway, Postgres 16 (Testcontainers), Gradle.

**Spec:** `docs/superpowers/plans/2026-11-29-roadmap-backlog.md` item E2; ADR 0019 in `vintem/docs/adr/`.

## Global Constraints

- Money as integer minor units; the ledger always balances; one effect per Idempotency-Key.
- Public text in English; `docs/how-it-works.pt-BR.md` in Portuguese.
- Every commit ends with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.
- Branch `e2-wallet-refund-credit` from `e1-wallet-pays-charge` (PR #21, not merged yet).

## Review Focus

- A merchant without balance refunding a wallet-paid charge must get the merchant's `insufficient-balance` message, not "the payer's wallet balance does not cover this charge" (today's mapping keys on `payerAccountId != null`, which becomes true for refunds). Test in Task 1.
- Two partial refunds of one wallet-paid charge: both credit the wallet, total never exceeds the paid amount. Test in Task 1.
- A pending wallet refund must not be resumed by the wallet rail's `pay` with the settlement's reference (refund keeps `payer_reference` NULL, so `paidBy` never matches). Test in Task 1: rail `pay` replay after a refund still answers the settlement's own result.
- Sandbox-bank-paid Pix refund still credits `sandbox:pix:settlement` (no payer). Test in Task 1.
- A refund resumed by `PendingOperationResumer` after a ledger outage still credits the wallet (payer stored on the row, not looked up at post time). Covered by storing it at reservation; test in Task 1 posts via the completer after a simulated pending row.

---

### Task 1: Payments credits the payer's wallet on refund

**Files:**
- Create: `services/payments/src/main/resources/db/payments/V12__refund_payer.sql`
- Modify: `services/payments/src/main/java/dev/vintem/payments/payment/PaymentService.java` (`refund`)
- Modify: `services/payments/src/main/java/dev/vintem/payments/payment/OperationCompleter.java` (`complete`, `describe`)
- Modify: `services/payments/src/main/java/dev/vintem/payments/payment/OperationRepository.java` (javadoc of `insertPending`)
- Modify: `services/payments/src/main/java/dev/vintem/payments/payment/PaymentOperation.java` (javadoc)
- Test: `services/payments/src/test/java/dev/vintem/payments/pix/WalletRefundApiTest.java`

**Interfaces:**
- Produces: a `REFUND` row with `payer_account_id` = the succeeded settlement's payer, `payer_reference` NULL; ledger entry description `Refund from <merchant name>`.

- [ ] **Step 1: Write the failing tests** in `WalletRefundApiTest extends PaymentsTestBase` (reuse `WalletRail`, `LedgerBalances`, `PaymentsApi`):
  - `fullRefundCreditsThePayersWallet`: fund 10 000, pay a 4 590 charge via the rail, `POST /payments/{id}/refunds {amountMinor: 4590}` → 200, status `REFUNDED`; payer balance back to 10 000; merchant balance back to before; the refund's ledger entry has postings on exactly {payer, merchant} and description `Refund from Padaria Central (sample)`.
  - `partialRefundsEachCreditTheWallet`: pay 5 000; refund 1 500 then 2 000 → `PARTIALLY_REFUNDED`, payer balance 10 000 − 5 000 + 3 500; a third refund of 1 501 → 422 `amount-exceeds-available`.
  - `sandboxBankPaidChargeStillCreditsPixClearing`: pay via `POST /sandbox/pix/{txid}/pay`, refund → `sandbox:pix:settlement` account in postings, no wallet.
  - `merchantWithoutBalanceGetsTheMerchantsError`: wallet-paid charge, drain the merchant (as `RefundWithoutBalanceTest` does), refund → 422 `insufficient-balance` whose detail is not the payer message; payer balance unchanged.
  - `railReplayAfterARefundStillAnswersTheSettlement`: pay with `ref-x`, refund fully, rail `pay` with `ref-x` again → 200 with the settlement's `ledgerEntryId`; payer balance unchanged by the replay.
  - `pendingRefundKeepsThePayer`: reserve the refund with the ledger down is heavy; instead assert `SELECT payer_account_id, payer_reference FROM payment_operation WHERE type='REFUND'` gives (payer, NULL) for the refund made above.
- [ ] **Step 2: Run** `./gradlew :services:payments:test --tests '*WalletRefundApiTest'` → FAIL (wallet not credited; constraint `payment_operation_payer_settlement` rejects the row once Step 3's service change lands).
- [ ] **Step 3: Implement.**
  - `V12__refund_payer.sql`: drop `payment_operation_payer` and `payment_operation_payer_settlement`; add `payment_operation_payer_kind CHECK ((type = 'PIX_SETTLEMENT' AND (payer_account_id IS NULL) = (payer_reference IS NULL)) OR (type = 'REFUND' AND payer_reference IS NULL) OR (type NOT IN ('PIX_SETTLEMENT','REFUND') AND payer_account_id IS NULL AND payer_reference IS NULL))`, with a comment.
  - `PaymentService.refund`: inside the locked block, `UUID payer = operations.settlementOf(paymentId).map(PaymentOperation::payerAccountId).orElse(null)`; `insertPending(..., payer, null)`.
  - `OperationCompleter.complete`: map to `payerInsufficientBalance()` only when `operation.type() == PIX_SETTLEMENT && payerAccountId != null`.
  - `OperationCompleter.describe`: REFUND with a payer → `"Refund from " + merchantName` (inject `MerchantRepository`; the description is the holder's statement title, so it carries no payment id); otherwise unchanged.
- [ ] **Step 4: Run** the new test class, then `./gradlew :services:payments:test` → all green.
- [ ] **Step 5: Commit** `payments: refunds of a wallet-paid charge credit that wallet`.

### Task 2: Wallet statement shows the refund

**Files:**
- Test: `services/wallet/src/test/java/dev/vintem/wallet/statement/StatementApiTest.java`
- Modify (if the stub rail needs it): the wallet's stub rail test helper

- [ ] **Step 1: Write the test** `refundFromAMerchantIsAnIncomingLineTitledByPayments`: pay a charge through the wallet (stub rail), then post the refund entry the way payments does (DEBIT merchant, CREDIT holder, description `Refund from <merchant>`) through the stub; `GET /me/statement` → newest line `kind OTHER`, `direction IN`, `title "Refund from <merchant>"`, `amountMinor` the refund, `balanceAfterMinor` restored; `GET /me` balance restored.
- [ ] **Step 2: Run** `./gradlew :services:wallet:test --tests '*StatementApiTest'`. It should pass with no production change; if it fails, fix the wallet, not the test.
- [ ] **Step 3: Commit** `wallet: statement test for a merchant refund`.

### Task 3: Docs

- ADR `docs/adr/0020-refunds-to-the-paying-wallet.md` (context, options: look up the payer at post time vs. store it on the refund; chosen: store; statement title from the ledger description vs. a wallet lookup; chosen: description).
- ADR 0019 last consequence → points to 0020.
- README: refund row in the API table and the ledger paragraph (~line 582) say a refund of a wallet-paid charge credits that wallet.
- `docs/how-it-works.pt-BR.md`: one paragraph in Portuguese.
- Commit `docs: ADR 0020, refunds credit the paying wallet`.

### Task 4: Verify

- `./gradlew cleanTest build` green; `cd apps/mobile && fvm flutter test` unchanged; compose smoke: holder pays a charge from the wallet, merchant refunds 1 500 then the rest, holder's `/me` balance and statement show both lines.
