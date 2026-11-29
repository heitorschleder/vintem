# P5 Merchant Dashboard Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A Next.js merchant dashboard for Vintém: payments list and detail, capture/void/refund,
API keys, webhook endpoints and the delivery log with manual retry.

**Architecture:** `apps/dashboard` is a Next.js App Router app that acts as a backend-for-frontend.
The merchant signs in by pasting an API key; the key is kept in an `httpOnly`, `SameSite=Strict`
cookie and only server code (server components and server actions) calls the payments API with it.
No browser JavaScript ever sees the key. One small backend addition: `GET /merchant` (who am I,
plus the id of the key used), so the dashboard can show the merchant name and mark the key the
session uses.

**Tech Stack:** Next.js 16 (App Router, server actions, `output: "standalone"`), React 19,
TypeScript strict, CSS Modules + CSS custom-property tokens (no UI library), Vitest for unit
tests, Playwright for end-to-end tests against the compose stack. Backend: Spring Boot 3.5 / Java 21.

**Spec:** `docs/superpowers/specs/2026-11-29-portfolio-roadmap-design.md` (Vitrine 1 — "Dashboard
do lojista (Next.js)") and backlog item P5 in `docs/superpowers/plans/2026-11-29-roadmap-backlog.md`.

## Global Constraints

- Web: Next.js + TypeScript (strict). Node 20.
- Money as integer minor units; no floating point when parsing or formatting amounts.
- Everything runs locally: `docker compose up` brings the dashboard up (port `8412`).
- Public text (README, ADRs, code, commits, UI copy) in English; `docs/how-it-works.pt-BR.md` in Portuguese.
- `CLAUDE.md` design rules are binding: dense tables for tabular data, no decorative gradients /
  shadows / emoji / oversized type, every state (loading, empty, error, success, disabled), status
  never by color alone, keyboard + visible focus, the environment labelled "Sandbox".
- No brand, name or visual of reference companies. Own identity: neutral greys, one accent colour.
- Never show a button whose backend does not exist.
- Every commit ends with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.
- ADR number: `0010` (`0009` is taken by the open P4 PR).

## Review Focus

1. Double-click on "Refund" (or a retried form post) → exactly one refund. The form carries an
   idempotency key generated when the page renders; the action sends it as `Idempotency-Key`.
   Pinned by the e2e test `refund submitted twice moves money once` (Task 8) and the unit test
   `refund action forwards the form's idempotency key` (Task 5).
2. Amount typed as `20,00`, `20.00`, `1.234,56`, `0`, `-5`, `abc`, `12,345` → parsed exactly to
   minor units or rejected with a field message before any API call. Pinned by `money.test.ts` (Task 2).
3. The merchant revokes the key the session is using, or the key is revoked elsewhere → next
   request lands on `/login` with "Your API key is no longer valid", no crash. Pinned by the
   unit test `401 clears the session and redirects` (Task 3) and the e2e test (Task 8).
4. Payments service down → an error panel with a retry link, not a stack trace. Pinned by
   `api client maps connection failure to ApiError unavailable` (Task 3) and `app/(app)/error.tsx`.
5. A new key or webhook secret is shown once, in the action result only — never in a URL,
   redirect or log. Pinned by the e2e test `new API key is shown once` (Task 8).

---

### Task 1: `GET /merchant`

**Files:**
- Create: `services/payments/src/main/java/dev/vintem/payments/merchant/MerchantController.java`
- Modify: `services/payments/src/main/java/dev/vintem/payments/merchant/CurrentMerchant.java` (add `KEY_HASH` attribute)
- Modify: `services/payments/src/main/java/dev/vintem/payments/merchant/ApiKeyAuthFilter.java` (set `KEY_HASH`)
- Modify: `services/payments/src/main/java/dev/vintem/payments/merchant/ApiKeyRepository.java` (add `Optional<UUID> idByHash(String hash)`)
- Test: `services/payments/src/test/java/dev/vintem/payments/merchant/MerchantApiTest.java`

**Interfaces:**
- Produces: `GET /merchant` → `200 {"id","name","ledgerAccountId","createdAt","apiKeyId"}`; `401` without a key.

- [ ] **Step 1: Failing test** `MerchantApiTest`:
  - `returnsTheMerchantOfTheKeyAndTheKeyId`: create a merchant via `TestMerchants.create`, create a
    second key via `POST /api-keys`; `GET /merchant` with the second key → `id` = merchant id,
    `name` = "Test merchant", `apiKeyId` = the second key's id.
  - `requiresAKey`: no key → `401`, problem type `unauthenticated`.
- [ ] **Step 2:** `./gradlew :services:payments:test --tests '*MerchantApiTest'` → FAIL (404).
- [ ] **Step 3:** Implement. `record MerchantView(UUID id, String name, UUID ledgerAccountId, Instant createdAt, UUID apiKeyId)`.
- [ ] **Step 4:** Test passes; README API table gets the row.
- [ ] **Step 5:** Commit `feat(payments): GET /merchant for the calling key`.

### Task 2: Dashboard scaffold, tokens, money and date formatting, CI

**Files:**
- Create: `apps/dashboard/` (`package.json`, `tsconfig.json` with `"strict": true`, `next.config.ts`
  with `output: "standalone"`, `eslint.config.mjs` (eslint-config-next), `vitest.config.ts`, `.gitignore`)
- Create: `apps/dashboard/app/tokens.css`, `apps/dashboard/app/globals.css`, `apps/dashboard/app/layout.tsx`
- Create: `apps/dashboard/lib/money.ts`, `apps/dashboard/lib/dates.ts`
- Test: `apps/dashboard/lib/money.test.ts`, `apps/dashboard/lib/dates.test.ts`
- Modify: `.github/workflows/ci.yml` (job `dashboard`: `npm ci`, `npm run lint`, `npm run typecheck`, `npm test`, `npm run build` in `apps/dashboard`)

**Interfaces:**
- Produces: `formatMinor(minor: number, currency: string): string` (`4590,"BRL"` → `R$ 45,90`, `-2000` → `-R$ 20,00`, `123456789` → `R$ 1.234.567,89`; integer arithmetic only).
- Produces: `parseAmount(input: string): { ok: true; minor: number } | { ok: false; error: string }`.
  Accepts `20`, `20,5`, `20,50`, `20.50`, `1.234,56`, `1234.56`, optional `R$` prefix and spaces.
  Rejects empty, zero, negative, more than 2 decimals, letters, ambiguous grouping (`12,345`).
  Rule: the last `,` or `.` followed by 1–2 digits is the decimal separator; other separators must be `.`
  thousands groups of 3.
- Produces: `formatDateTime(iso: string): string` in `DASHBOARD_TIME_ZONE` (default `America/Sao_Paulo`),
  format `29 Nov 2026, 14:05`; `formatRelative` not needed.
- Scripts: `dev` (port 8412), `build`, `start`, `lint`, `typecheck` (`tsc --noEmit`), `test` (`vitest run`), `e2e` (`playwright test`).

- [ ] **Step 1:** Failing tests for every example above (each accepted input with its minor value; each rejected input with a non-empty `error`).
- [ ] **Step 2:** `npm test` → FAIL.
- [ ] **Step 3:** Implement. Tokens: neutral grey scale, one accent (deep teal), status colours
  (success, warning, danger, info) each paired with text labels; type scale 12/13/14/16/20 px; spacing 4-px
  scale; radius 4 px; system font stack + tabular numerals for amounts.
- [ ] **Step 4:** `npm test`, `npm run lint`, `npm run typecheck`, `npm run build` all pass.
- [ ] **Step 5:** Commit `feat(dashboard): scaffold with tokens and money formatting`.

### Task 3: Payments API client, session, sign-in, app shell

**Files:**
- Create: `apps/dashboard/lib/types.ts` (Payment, PaymentPage, ApiKey, IssuedKey, WebhookEndpoint, CreatedEndpoint, Delivery, Attempt, MerchantView — mirror the Java records)
- Create: `apps/dashboard/lib/api.ts`, `apps/dashboard/lib/session.ts`, `apps/dashboard/lib/problems.ts`
- Create: `apps/dashboard/app/login/page.tsx`, `apps/dashboard/app/login/actions.ts`
- Create: `apps/dashboard/app/(app)/layout.tsx` (sidebar ≥ 900px, top bar below; merchant name; "Sandbox" label; sign out), `app/(app)/error.tsx`, `app/(app)/loading.tsx`, `app/page.tsx` (redirect to `/payments`)
- Test: `apps/dashboard/lib/api.test.ts`, `apps/dashboard/lib/problems.test.ts`

**Interfaces:**
- Produces: `class ApiError extends Error { status: number; type: string; detail: string }` with
  `type` = the last path segment of the problem `type` (`insufficient-balance`), `"unavailable"`
  when the service cannot be reached, `"unknown"` otherwise.
- Produces: `paymentsFetch<T>(apiKey: string, path: string, init?: { method?: string; body?: unknown; idempotencyKey?: string }): Promise<T>`
  — base URL `PAYMENTS_BASE_URL` (default `http://localhost:8411`), `cache: "no-store"`, 10 s timeout, `204` → `undefined`.
- Produces: `session.ts`: `readApiKey(): Promise<string | null>`, `requireApiKey(): Promise<string>`
  (redirects to `/login`), `startSession(key)`, `endSession()`; cookie `vintem_session`, `httpOnly`,
  `sameSite: "strict"`, `path: "/"`, `secure` when `DASHBOARD_COOKIE_SECURE=true`, 8 h max age.
- Produces: `api(path, init)` in `lib/api.ts` = `paymentsFetch` with the session key; on `401` it
  ends the session and redirects to `/login?reason=invalid-key`.
- Produces: `problemMessage(error: ApiError): string` — UI copy for every payments problem type the
  dashboard can trigger (`insufficient-balance`, `amount-exceeds-available`, `invalid-state`,
  `last-api-key`, `endpoint-limit`, `idempotency-in-progress`, `ledger-unavailable`, `validation` →
  the API's `detail`, `unavailable`), fallback "The payments service returned an error (status N)".
- Sign-in validates the pasted key with `GET /merchant` before starting the session; wrong format or
  `401` → "This API key is not valid." The page states that keys start with `vk_test_` and that the
  compose sample key is in the README; it does not prefill it.

- [ ] **Step 1:** Failing tests against a throwaway `node:http` server on a random port:
  `parses problem+json into ApiError`, `sends bearer key and idempotency key`,
  `api client maps connection failure to ApiError unavailable` (closed port), `204 returns undefined`;
  `problemMessage` cases; `401 clears the session and redirects` (mock `next/headers` cookies and
  `next/navigation` redirect with `vi.mock`).
- [ ] **Step 2:** `npm test` → FAIL. **Step 3:** implement. **Step 4:** tests, lint, typecheck pass.
- [ ] **Step 5:** Commit `feat(dashboard): API client, session and sign-in`.

### Task 4: Payments list and detail

**Files:**
- Create: `apps/dashboard/app/(app)/payments/page.tsx`, `app/(app)/payments/[id]/page.tsx`
- Create: `apps/dashboard/components/StatusBadge.tsx` (text + colour + shape, never colour alone), `components/DataTable.module.css`, `components/EmptyState.tsx`, `components/PageHeader.tsx`
- Create: `apps/dashboard/lib/payments.ts` (pure helpers)
- Test: `apps/dashboard/lib/payments.test.ts`

**Interfaces:**
- Produces: `refundableMinor(p: Payment): number` = `capturedMinor - refundedMinor` when status is
  `CAPTURED | PAID | PARTIALLY_REFUNDED`, else 0; `availableActions(p: Payment): Array<"capture" | "void" | "refund">`
  (`AUTHORIZED` → capture, void; refundable > 0 → refund); `methodLabel(p)` → `Card •••• 1111` / `Pix`.
- List: columns Created, Description, Method, Status, Amount (right-aligned, tabular), Refunded;
  row links to detail; 25 per page via `?startingAfter=`; "Next page" when `hasMore`, "First page"
  when on a later page. Below 700 px the table becomes a two-line list (description + amount / status + date).
- Detail: definition list (id with copy-free monospace, method, status, amount, captured, refunded,
  decline reason, created, updated), risk score with signals table for cards, Pix txid/expiry/copy-paste for Pix.
- Empty state: "No payments yet. Create one with the API (see README, Payments walkthrough)."

- [ ] **Step 1:** Failing tests for `refundableMinor`, `availableActions` for every status, `methodLabel`.
- [ ] **Step 2–4:** fail, implement, pass; manual check with `npm run dev` against compose.
- [ ] **Step 5:** Commit `feat(dashboard): payments list and detail`.

### Task 5: Capture, void, refund

**Files:**
- Create: `apps/dashboard/app/(app)/payments/[id]/actions.ts`, `app/(app)/payments/[id]/PaymentActions.tsx` (client component, `useActionState`)
- Test: `apps/dashboard/app/(app)/payments/[id]/actions.test.ts`

**Interfaces:**
- Produces: server actions `capturePayment`, `voidPayment`, `refundPayment`, each
  `(prev: ActionResult, form: FormData) => Promise<ActionResult>` with
  `type ActionResult = { status: "idle" } | { status: "error"; message: string } | { status: "done"; message: string }`.
  Form fields: `paymentId`, `idempotencyKey` (hidden, `crypto.randomUUID()` generated by the server
  page render), `amount` (refund only).
- Refund validates with `parseAmount` and `≤ refundableMinor` (message "At most R$ X can be refunded")
  before calling `POST /payments/{id}/refunds` with `{amountMinor}`; capture sends no body (full capture);
  void and capture ask nothing more. Success → `revalidatePath` of the payment and the list, message
  "Refunded R$ 20,00". Buttons disabled while pending (`useFormStatus`). Void is a two-step inline
  confirm (it cannot be undone); refund is not (the amount field is the confirmation).

- [ ] **Step 1:** Failing tests with `paymentsFetch` mocked: `refund action forwards the form's idempotency key`,
  `rejects an amount above the refundable amount without calling the API`, `maps insufficient-balance to its message`.
- [ ] **Step 2–4:** fail, implement, pass.
- [ ] **Step 5:** Commit `feat(dashboard): capture, void and refund`.

### Task 6: API keys

**Files:**
- Create: `apps/dashboard/app/(app)/api-keys/page.tsx`, `actions.ts`, `CreateKeyForm.tsx`, `RevokeKeyButton.tsx`
- Test: `apps/dashboard/app/(app)/api-keys/actions.test.ts`

**Interfaces:**
- Consumes: `GET /merchant` → `apiKeyId` to mark "This session".
- Table: Label, Key (`vk_test_…` + hint), Created, Last used, Status (Active / Revoked on date).
  Create form (label, required, ≤ 100 chars) → result panel showing the full key once with a copy
  button and "Store it now; it is not shown again." Revoke: two-step inline confirm; for the session's
  own key the confirm text says "This signs you out." and success ends the session and redirects to
  `/login?reason=key-revoked`. `last-api-key` → its message.

- [ ] **Step 1:** Failing tests: `create returns the key only in the action result`, `revoking the session key ends the session`, `label is required`.
- [ ] **Step 2–4:** fail, implement, pass.
- [ ] **Step 5:** Commit `feat(dashboard): API keys`.

### Task 7: Webhooks — endpoints and delivery log

**Files:**
- Create: `apps/dashboard/app/(app)/webhooks/page.tsx` (endpoints + deliveries), `webhooks/deliveries/[id]/page.tsx`, `webhooks/actions.ts`, `AddEndpointForm.tsx`, `DeleteEndpointButton.tsx`, `RetryDeliveryButton.tsx`
- Test: `apps/dashboard/app/(app)/webhooks/actions.test.ts`

**Interfaces:**
- Endpoints table (URL, Created, delete with inline confirm: "Pending deliveries to it are marked failed").
  Add form (URL) → secret shown once. At 5 endpoints the form is replaced by the limit message.
- Deliveries: filters `status` (All, Pending, Succeeded, Failed) and `endpoint` as links (`?status=`,
  `?endpoint=`), latest 50; columns Event, Status, Attempts, Last response (status code or error), Next attempt / Completed, Created.
- Delivery detail: summary, attempts table (time, response status or error, duration ms), payload
  as pretty-printed JSON in `<pre>`; "Retry now" only when `FAILED`.

- [ ] **Step 1:** Failing tests: `add endpoint returns the secret only in the action result`, `retry maps invalid-state to its message`, `invalid URL shows the API detail`.
- [ ] **Step 2–4:** fail, implement, pass.
- [ ] **Step 5:** Commit `feat(dashboard): webhook endpoints and delivery log`.

### Task 8: Compose, end-to-end tests, docs

**Files:**
- Create: `apps/dashboard/Dockerfile` (node:20-alpine, multi-stage, standalone output, non-root), `apps/dashboard/.dockerignore`
- Modify: `compose.yaml` (service `dashboard`, `${DASHBOARD_PORT:-8412}:3000`, `PAYMENTS_BASE_URL=http://payments:8080`, depends on payments healthy)
- Create: `apps/dashboard/playwright.config.ts`, `apps/dashboard/e2e/dashboard.spec.ts`
- Create: `docs/adr/0010-merchant-dashboard.md`; Modify: `README.md`, `docs/how-it-works.pt-BR.md`
- Create: `docs/plans/2026-11-29-p5-merchant-dashboard.md` (copy of this plan)

**Interfaces:**
- e2e (base URL `DASHBOARD_URL`, default `http://localhost:8412`; `PAYMENTS_URL`, `LEDGER_URL`): each test
  creates a fresh BRL LIABILITY account in the ledger, then a merchant on it through the admin API
  (one merchant per account), then seeds payments through the payments API. Tests:
  `sign in with a wrong key shows an error`, `lists payments and opens one`,
  `refund submitted twice moves money once` (double-click the submit button; then the payment shows
  one refund), `new API key is shown once`, `revoking the session key signs out`,
  `delivery log shows a failed attempt` (endpoint on a closed port → the delivery shows the
  connection error, and no "Retry now" while `PENDING`; reaching `FAILED` takes 8 attempts ≈ 32 min,
  so manual retry is covered by the backend tests and the unit test).
- Screenshots for §10 at 390 px and 1440 px of every screen, saved outside the repo (`/tmp/p5-shots`).

- [ ] **Step 1:** Dockerfile + compose; `docker compose up --build -d`; `curl -s localhost:8412/login` → 200.
- [ ] **Step 2:** Write e2e specs; `npm run e2e` → all pass against the stack.
- [ ] **Step 3:** ADR 0010 (BFF with key in httpOnly cookie as a sandbox shortcut; production would have dashboard users
  and the BFF would act with a scoped credential; idempotency key per rendered form; no UI library — own tokens for S3).
  README "Dashboard" section; pt-BR study guide section.
- [ ] **Step 4:** `./gradlew build` and dashboard `npm run lint && npm run typecheck && npm test && npm run build` green; `docker compose down -v`.
- [ ] **Step 5:** Commit `docs: dashboard ADR, README and study guide; compose service`.
