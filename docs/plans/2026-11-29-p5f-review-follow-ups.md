# P5F — vintem#6 Review Follow-ups Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Pin repeated refunds on one dashboard page with an e2e test, and turn the `GET /merchant` 500 on a missing key row into the filter's 401 problem.

**Architecture:** One Playwright test in `apps/dashboard/e2e/dashboard.spec.ts` (fix the dashboard if it fails). One error factory in `PaymentException` shared by `ApiKeyAuthFilter` and `MerchantController`, so both 401s carry the same type, detail and `WWW-Authenticate: Bearer` header.

**Tech Stack:** Spring Boot 3 (Java 21), MockMvc standalone, Next.js 16, Playwright.

**Spec:** backlog item P5F in `docs/superpowers/plans/2026-11-29-roadmap-backlog.md` (owner-written, two numbered items).

## Global Constraints

- Every commit ends with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.
- Public text in English. `docs/DESIGN-RULES.md` §10 self-review before PR.
- Problem type URIs: `https://vintem.dev/problems/<slug>`; the unauthenticated slug is `unauthenticated`.

## Review Focus

- The rejected 500,00 attempt used the form's idempotency key. If the API stored that 422 under the key, the following 10,00 replays the error or conflicts → the test must run the 10,00 with no reload in between (it does).
- After a successful refund the form must carry a fresh key; reusing it for 5,00 would give `409 idempotency-conflict` → test asserts the 5,00 succeeds and `refundedMinor == 1500`.
- The admin-token 401 (`X-Admin-Token`) is not a Bearer challenge → it must not gain `WWW-Authenticate: Bearer`; only API-key 401s do.
- Filter detail text must not change (dashboard and SDKs may show it) → keep `send a valid API key as 'Authorization: Bearer vk_test_...'`.

---

### Task 1: Refund again on the same page (e2e)

**Files:** Modify `apps/dashboard/e2e/dashboard.spec.ts`

- [ ] **Step 1:** Add `test("refunds again on the same page after a refused one", …)`: `capturedCardPayment(request, key, 12000, "Order 3003")`, sign in, open the payment. Fill `500,00` + click Refund → expect "That is more than this payment has left to capture or refund." visible. Fill `10,00` + Refund → expect "Refunded R$ 10,00." Fill `5,00` + Refund → expect "Refunded R$ 5,00.". Then `expect.poll` on `GET /payments/{id}` → `{ status: "PARTIALLY_REFUNDED", refundedMinor: 1500 }`. No `page.reload()`/`goto` between steps.
- [ ] **Step 2:** Run against the stack (`docker compose up -d --build` from repo root, then `npx playwright test -g "refunds again"`). If it fails, debug the dashboard (systematic-debugging) and fix the cause, with a unit test where the cause is in an action.
- [ ] **Step 3:** Commit `test(dashboard): refund again on the same page after a refused amount`.

### Task 2: `/merchant` returns 401 when the key row is gone

**Files:**
- Modify: `services/payments/src/main/java/dev/vintem/payments/error/PaymentException.java`, `ProblemHandler.java`
- Modify: `services/payments/src/main/java/dev/vintem/payments/merchant/ApiKeyAuthFilter.java`, `MerchantController.java`
- Create: `services/payments/src/test/java/dev/vintem/payments/merchant/MerchantControllerTest.java`

**Interfaces:** `PaymentException.apiKeyRejected()` → 401, slug `unauthenticated`, detail `PaymentException.API_KEY_REJECTED` (the filter's current text), `challenge()` = `"Bearer"`; `unauthenticated(detail)` keeps `challenge()` null. `ProblemHandler.handlePayment` sets `WWW-Authenticate` when `challenge() != null`.

- [ ] **Step 1:** Test `MerchantControllerTest.keyRowGoneAfterAuthenticationIs401`: standalone MockMvc with `new MerchantController(repo)` where `repo` is an `ApiKeyRepository` subclass whose `idByHash` returns `Optional.empty()`, controller advice `new ProblemHandler()`; `GET /merchant` with request attrs `CurrentMerchant.ATTRIBUTE` (a `Merchant`) and `CurrentMerchant.KEY_HASH`. Assert 401, `WWW-Authenticate: Bearer`, `type` = `https://vintem.dev/problems/unauthenticated`, `detail` = filter text.
- [ ] **Step 2:** Run `./gradlew :services:payments:test --tests '*MerchantControllerTest'` → FAIL (500).
- [ ] **Step 3:** Implement the interfaces above; filter `reject` uses `API_KEY_REJECTED`; controller `orElseThrow(PaymentException::apiKeyRejected)`.
- [ ] **Step 4:** Add to `AdminApiTest` (or existing admin 401 test) an assertion that the admin 401 has no `WWW-Authenticate` header. Run the payments module tests → PASS.
- [ ] **Step 5:** Commit `fix(payments): 401 instead of 500 when the API key row disappears mid-request`.
