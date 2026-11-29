# P6F Review Follow-ups (vintem#8) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Close the sign-in lockout bypass under concurrency and stop the Confirm Pix amount field from keeping focus after an unconfirmed (503/offline) send.

**Architecture:** The wallet serializes sign-ins per CPF by locking its `sign_in_throttle` row for the whole attempt. Today the row may not exist, so nothing is locked. Upsert an empty row first (`ON CONFLICT DO NOTHING`), then `SELECT … FOR UPDATE`; `reset` zeroes the row instead of deleting it. Mobile: unfocus the form when the attempt ends unconfirmed.

**Tech Stack:** Java 21, Spring Boot 3, JdbcClient, Postgres 16 (Testcontainers); Flutter 3.35.7 (fvm), flutter_test.

**Spec:** `docs/superpowers/plans/2026-11-29-roadmap-backlog.md` → item P6F.

## Global Constraints

- Repo `vintem`, branch `p6f-review-follow-ups` from `main`. One PR titled `[P6F] …`.
- Commits end with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.
- Lockout limit stays `vintem.wallet.session.max-failed-sign-ins: 5`, lockout `15m`. No API/response changes.
- Unknown and known CPFs must still behave identically (same status, body, BCrypt cost).

## Review Focus

- Concurrent wrong passwords on a fresh CPF → at most 5 × 401, rest 429 (Task 1 test).
- Same after a successful sign-in resets the counter (Task 1 test).
- Concurrent requests for one CPF must not deadlock or 500 on the insert race (Task 1 test asserts only 401/429).
- Existing sequential lockout, reset and unknown-CPF tests stay green (Task 1 run).
- After a 503 neither form field has focus; a definite error still lets the holder edit (Task 2 test + existing tests).

---

### Task 1: Lock the throttle row whether or not it exists

**Files:**
- Modify: `services/wallet/src/main/java/dev/vintem/wallet/session/SignInThrottleRepository.java` (`lockedUntil`, `reset`)
- Test: `services/wallet/src/test/java/dev/vintem/wallet/session/SignInThrottleConcurrencyTest.java` (new, extends `WalletTestBase`)

**Interfaces:** unchanged signatures: `Optional<Instant> lockedUntil(String documentHash)`, `void reset(String documentHash)`.

- [ ] **Step 1: Write the failing tests**
  - `concurrentWrongPasswordsOnAFreshDocumentFailAtMostMaxTimes`: `newHolder(...)`; 40 threads released by a latch each call `api().signIn(doc, "wrong")`; collect statuses. Assert every status ∈ {401, 429}, `count(401) <= 5`, `count(429) >= 35`.
  - `concurrentWrongPasswordsAfterASuccessfulSignInFailAtMostMaxTimes`: one successful sign-in first (row exists, counter zero), then the same 40-thread burst, same assertions.
- [ ] **Step 2: Run** `./gradlew :services:wallet:test --tests '*SignInThrottleConcurrencyTest'` → first test FAILS (more than 5 × 401).
- [ ] **Step 3: Implement**
  - `lockedUntil`: first `INSERT INTO sign_in_throttle (document_hash, failed_sign_ins) VALUES (:hash, 0) ON CONFLICT (document_hash) DO NOTHING`, then the existing `SELECT … FOR UPDATE` (now always finds the row). Update the Javadoc: every attempt for a document waits for the one before it.
  - `reset`: `UPDATE sign_in_throttle SET failed_sign_ins = 0, locked_until = NULL WHERE document_hash = :hash` (keeps the row, so the next burst still serializes on it).
- [ ] **Step 4: Run** the wallet test suite `./gradlew :services:wallet:test` → all PASS, including `SessionApiTest`.
- [ ] **Step 5: Commit** `fix(wallet): lock the sign-in throttle row even on a document's first attempt`.

### Task 2: Unfocus the Confirm Pix form when a send ends unconfirmed

**Files:**
- Modify: `apps/mobile/lib/screens/confirm_transfer_screen.dart` (`_send`, the 5xx/offline branch)
- Test: `apps/mobile/test/screens/confirm_transfer_test.dart`

- [ ] **Step 1: Write the failing test** `after a 503 no field keeps focus`: `gateway.onTransfer = (_) async => throw problem(503, 'ledger-unavailable')`; `openConfirm`; `tester.tap(amountField)`; `enterText(amountField, '1234')`; tap `Send R$ 12,34`; `pumpAndSettle`. Assert `tester.widget<EditableText>(find.descendant(of: amountField, matching: find.byType(EditableText))).focusNode.hasFocus` is false, same for `descriptionField`, and `FocusManager.instance.primaryFocus` is not inside either field.
- [ ] **Step 2: Run** `fvm flutter test test/screens/confirm_transfer_test.dart` → new test FAILS.
- [ ] **Step 3: Implement**: in the unconfirmed branch call `FocusScope.of(context).unfocus()` (both fields become read-only, so no field should hold the caret/selection).
- [ ] **Step 4: Run** `fvm flutter analyze && fvm flutter test` → all PASS.
- [ ] **Step 5: Commit** `fix(mobile): drop focus from the Pix form when a send is unconfirmed`.
