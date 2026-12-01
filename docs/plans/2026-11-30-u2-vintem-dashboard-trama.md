# U2 — Vintém merchant dashboard on Trama, redesigned — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** The Vintém merchant dashboard (`vintem/apps/dashboard`) uses the shared `trama` kit (vendored tarball, 0.2.0) instead of its own copies, and gets the "visual richness" redesign: icon sidebar with the Vintém mark, a summary row from real API data, method icons, icon status badges and row actions, empty states with icons, and a payment page with a status timeline.

**Architecture:** Two small, additive read endpoints in the payments service supply the data the UI lacks (`GET /payments/summary`, `GET /payments/{id}/operations`). The dashboard swaps its local components for Trama's one page at a time, deletes the local copies, and keeps domain logic (labels, tones, timeline, summary maths) in `lib/` as pure, unit-tested functions.

**Tech Stack:** Java 21 / Spring Boot 3 / JdbcClient / Testcontainers (payments); Next.js 16, React 19, TypeScript strict, Vitest, Playwright (dashboard); `@heitorschleder/trama` 0.2.0 + `lucide-react` 1.84.0.

**Spec:** `docs/superpowers/plans/2026-11-29-roadmap-backlog.md` item U2, and `docs/DESIGN-RULES.md` "Visual richness".

## Global Constraints

- Trama comes from `trama` branch `u1-kit-components` (PR trama#2, not merged yet): `npm run vendor -- ../vintem/apps/dashboard` writes `vendor/heitorschleder-trama-0.2.0.tgz`; install it as `"@heitorschleder/trama": "file:vendor/heitorschleder-trama-0.2.0.tgz"`, plus `"lucide-react": "1.84.0"` (exact, ADR 0003 of trama).
- Theme: `@heitorschleder/trama/styles.css` then `@heitorschleder/trama/themes/vintem.css` in `app/layout.tsx`.
- Money stays integer minor units; no float anywhere in summary maths (approval rate is the only ratio and is only displayed).
- Every icon sits next to a label or has an accessible name. No emoji, no gradients, no invented figures.
- Copy `docs/DESIGN-RULES.md` "Visual richness" section into `vintem/CLAUDE.md` in this PR.
- PR body: before/after screenshots at 390 and 1440 px; re-record `docs/media/` dashboard GIF (`npm run demo`).
- Commits end with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.

## Review Focus

- Day boundary: "today" is the merchant's day in `DASHBOARD_TIME_ZONE` (default America/Sao_Paulo), not UTC — a payment at 22:00 BRT is still today. Test in `lib/summary.test.ts`.
- No card attempts today → approval rate shows "—" with "No card payments today", never `NaN%` or `0%`. Test in `lib/summary.test.ts`.
- Summary endpoint is merchant-scoped: another merchant's payments never count. Test in `PaymentSummaryApiTest`.
- Summary unavailable (payments 5xx) must not take down the payments list: the row shows an inline notice, the table still renders. Handled in `SummaryRow` with try/catch; covered by the e2e list test still passing and a unit test of `loadSummary` mapping errors to `null`.
- Operations of another merchant's payment → 404 `payment-not-found`, same as `GET /payments/{id}`. Test in `PaymentOperationsApiTest`.

---

### Task 1: Payments service — summary and operations endpoints

**Files:**
- Create: `services/payments/src/main/java/dev/vintem/payments/payment/PaymentSummary.java`, `OperationView.java`
- Modify: `PaymentController.java`, `PaymentService.java`, `PaymentRepository.java`, `OperationRepository.java`
- Test: `services/payments/src/test/java/dev/vintem/payments/payment/PaymentSummaryApiTest.java`, `PaymentOperationsApiTest.java`

**Interfaces:**
- Produces `GET /payments/summary?from=<ISO instant>&to=<ISO instant, optional, default now>&currency=<ISO 4217, default BRL>` →
  `{ "from", "to", "currency", "paymentCount", "cardApproved", "cardDeclined", "volumeMinor", "refundedMinor", "refundCount" }`.
  - `paymentCount`: payments created in `[from, to)`.
  - `cardApproved` / `cardDeclined`: CARD payments created in the window with status ≠ `DECLINED` / = `DECLINED`.
  - `volumeMinor`: sum of `amount_minor` of SUCCEEDED `CAPTURE` and `PIX_SETTLEMENT` operations with `completed_at` in the window.
  - `refundedMinor` / `refundCount`: same for SUCCEEDED `REFUND` operations.
  - `from` missing or `from >= to` or window > 31 days → 422 `validation`.
- Produces `GET /payments/{id}/operations` → `{ "data": [{ "id", "type", "amountMinor", "status", "failureReason", "createdAt", "completedAt" }] }`, oldest first; foreign/unknown id → 404 `payment-not-found`.

- [ ] Step 1: Write `PaymentSummaryApiTest`: (a) fresh merchant authorizes 1000 and captures it, authorizes 500 and refunds 200 after capture, plus one declined card (use the sandbox decline card from `CardPaymentApiTest`) and one Pix charge; `from = now - 1h` → `paymentCount 4, cardApproved 2, cardDeclined 1, volumeMinor 1500, refundedMinor 200, refundCount 1`; another merchant's payments not counted. (b) `from = now + 1h, to = now + 2h` → all zero. (c) missing `from`, `from >= to`, 32-day window → 422 `validation`.
- [ ] Step 2: Write `PaymentOperationsApiTest`: captured-then-refunded card → `[CAPTURE SUCCEEDED, REFUND SUCCEEDED]` with amounts and non-null `completedAt`; other merchant's id → 404 `payment-not-found`.
- [ ] Step 3: Run `./gradlew :services:payments:test --tests '*Summary*' --tests '*OperationsApi*'` → FAIL (404/compile).
- [ ] Step 4: Implement: `PaymentRepository.summary(UUID merchantId, String currency, Instant from, Instant to)` (one SQL with `count(*) FILTER (...)`), `OperationRepository.summary(...)` joined on `payment.merchant_id` and `currency`, `OperationRepository.listOf(UUID paymentId)`; `PaymentService.summary(...)` validates; controller adds `@GetMapping("/summary")` (Spring matches the literal path before `/{id}`) and `@GetMapping("/{id}/operations")`.
- [ ] Step 5: Run the two tests, then the whole payments suite → PASS.
- [ ] Step 6: Document both endpoints in the README API table; commit.

### Task 2: Dashboard adopts Trama (no visual redesign yet)

**Files:**
- Create: `apps/dashboard/vendor/heitorschleder-trama-0.2.0.tgz`
- Modify: `package.json`, `package-lock.json`, `app/layout.tsx`, `app/globals.css`, every file importing `@/components/*`, `Dockerfile` (copy `vendor/` before `npm ci`), `.dockerignore` if it excludes vendor
- Delete: `components/*` that Trama replaces (`StatusBadge`, `EmptyState`, `PageHeader`, `Notice`, `SubmitButton`, `CopyButton`, `SecretReveal`, `SandboxTag`, `LoadError`, `controls.module.css`, `table.module.css` and their CSS), `app/tokens.css`, `lib/money.ts` if Trama's `formatMinor` matches its tests (move its test cases to assert Trama's output, then delete).
- Test: existing Vitest + Playwright suites.

- [ ] Step 1: Vendor and install the tarball and `lucide-react@1.84.0`; import Trama styles and Vintém theme in `app/layout.tsx`; drop `tokens.css`, keep only app-specific layout rules in `globals.css` using Trama tokens.
- [ ] Step 2: Replace imports page by page (`PageHeader` gets `linkAs={Link}`; tables use `Table` + `tr-num`; buttons use `Button`/`buttonClass`; forms use `Field`/`Input`/`Select`). `lib/payments.ts` re-exports Trama's `Tone` type instead of declaring its own.
- [ ] Step 3: `npm run lint && npm run typecheck && npm test && npm run build` → green; `npm run e2e` against the running stack → green (selectors that relied on old class names updated, assertions unchanged).
- [ ] Step 4: `docker compose build dashboard` succeeds. Commit.

### Task 3: Shell — icon sidebar, Vintém mark, merchant avatar

**Files:**
- Create: `apps/dashboard/components/VintemMark.tsx` (inline SVG logo mark: a coin outline with a "V" cut, 1 colour = `currentColor`, `aria-hidden`; text "Vintém" next to it)
- Modify: `app/(app)/layout.tsx`, `app/(app)/NavLinks.tsx`, `app/(app)/shell.module.css`, `app/login/page.tsx` (mark on sign-in)
- Test: e2e `lists payments and opens one` asserts `getByRole("link", { name: "Payments" })` has `aria-current="page"`.

- [ ] Step 1: Add the e2e assertion; run → FAIL only if NavItem not wired (it currently passes with old NavLinks; keep it as a guard).
- [ ] Step 2: `NavLinks` renders Trama `NavItem` (`CreditCard` Payments, `Webhook` Webhooks, `KeyRound` API keys) with `linkAs={Link}`; sidebar footer: `Avatar decorative` + merchant name + sign-out `Button` with `LogOut` icon. Mobile (<900 px): top bar with mark, horizontal icon+label nav.
- [ ] Step 3: e2e green; commit.

### Task 4: Payments list — summary row, method icons, row actions, empty states

**Files:**
- Create: `apps/dashboard/lib/summary.ts`, `lib/summary.test.ts`, `app/(app)/payments/SummaryRow.tsx`, `components/MethodLabel.tsx`
- Modify: `app/(app)/payments/page.tsx`, `payments.module.css`, `lib/types.ts` (`PaymentSummary`)
- Test: `lib/summary.test.ts`, e2e

**Interfaces:**
- `startOfToday(now: Date, timeZone: string): Date` — midnight of `now`'s calendar day in `timeZone`, as an instant.
- `summaryFigures(s: PaymentSummary): { volume: string; approval: { value: string; note: string }; refunds: { value: string; note: string } }`.
- `loadSummary(now?: Date): Promise<PaymentSummary | null>` — `null` on `ApiError`/network failure (logs once).

- [ ] Step 1: Tests: `startOfToday(new Date("2026-11-30T01:30:00Z"), "America/Sao_Paulo")` → `2026-11-29T03:00:00.000Z`; `…T12:00:00Z` → `2026-11-30T03:00:00.000Z`. `summaryFigures` with `cardApproved 3, cardDeclined 1` → approval `"75%"`, note `"3 of 4 card payments"`; with `0, 0` → `"—"`, `"No card payments today"`; refunds `refundedMinor 1500, refundCount 2` → `"R$ 15,00"`, `"2 refunds"`; 1 → `"1 refund"`. Rate rounds half up to whole percent (`2 of 3` → `"67%"`).
- [ ] Step 2: Run `npm test -- summary` → FAIL; implement; → PASS.
- [ ] Step 3: `SummaryRow` (server component, own `Suspense` boundary so the table is not held up): three `StatCard`s in `tr-stat-row` — "Captured today" (`Banknote`), "Card approval today" (`ShieldCheck`), "Refunded today" (`Undo2`); notes as small muted text under the row; on `null` a `Notice tone="error"`: "Today's figures could not be loaded." Label "Sandbox data" stays via the shell `SandboxTag`.
- [ ] Step 4: `MethodLabel`: `QrCode` + "Pix" / `CreditCard` + "Card •••• 4242". Use in list and detail.
- [ ] Step 5: Table rows get a trailing icon link "Open" (`ChevronRight`, accessible name `Open payment <description>`); empty states get icons (`Receipt` no payments, `History` no older).
- [ ] Step 6: e2e: `lists payments and opens one` additionally asserts `getByText("Captured today")` visible; green. Commit.

### Task 5: Payment detail — timeline and clearer layout

**Files:**
- Create: `apps/dashboard/lib/timeline.ts`, `lib/timeline.test.ts`, `app/(app)/payments/[id]/Timeline.tsx`, `timeline.module.css`
- Modify: `app/(app)/payments/[id]/page.tsx`, `load.ts` (`loadOperations`), `lib/types.ts` (`PaymentOperation`)

**Interfaces:**
- `type TimelineStep = { key: string; label: string; detail?: string; at: string | null; state: "done" | "failed" | "pending"; icon: "created" | "authorized" | "declined" | "captured" | "paid" | "refunded" | "voided" | "expired" | "waiting" }`
- `paymentTimeline(payment: Payment, operations: PaymentOperation[], now: Date): TimelineStep[]` — order by time, pending last.

- [ ] Step 1: Tests (amounts via `formatMinor`): card captured + refunded → `["Card payment created", "Authorized", "Captured R$ 120,00", "Refunded R$ 10,00"]`; declined card → `["Card payment created", "Declined"]` with `detail` = decline reason, state `failed`; voided → last step "Authorization voided" at `updatedAt`; Pix pending → `["Pix charge created", "Waiting for payment"]` last `pending` with detail `Expires <formatted>`; Pix expired → "Expired" at `pix.expiresAt`; Pix paid → "Paid"; a PENDING refund op → "Refund of R$ x in progress" pending; FAILED op → state `failed`, detail `failureReason`.
- [ ] Step 2: Run → FAIL; implement; → PASS.
- [ ] Step 3: `Timeline` renders an `<ol>` with lucide icon per `icon` key, label, time (`formatDateTime`, `<time dateTime>`), connector line; state shown by icon + text, not colour alone.
- [ ] Step 4: Page layout: header (title, `MethodLabel` + amount, badge); two columns ≥1100 px — left: summary details + actions (action buttons get `Check` capture, `Ban` void, `Undo2` refund icons) + Pix + risk; right: Timeline panel. One column below. Operations load failure → Timeline shows a `Notice` and the rest of the page renders.
- [ ] Step 5: e2e `refund submitted twice moves money once` additionally asserts the timeline lists exactly one "Refunded" step; green. Commit.

### Task 6: Webhooks, delivery, API keys, sign-in — icons and empty states

**Files:** `app/(app)/webhooks/*`, `app/(app)/api-keys/*`, `app/login/*`

- [ ] Step 1: Delivery statuses via `StatusBadge` icons (`CircleCheck`/`RotateCw` pending/`CircleX`); retry `RotateCw`, delete `Trash2`, revoke `KeyRound`/`Ban`, add endpoint `Plus`, new key `Plus`; filter selects get `Filter` adornment on the Apply button; empty states with `Webhook`, `Inbox`, `KeyRound`.
- [ ] Step 2: lint/typecheck/test/e2e green. Commit.

### Task 7: Docs, screenshots, GIF, CLAUDE.md

- [ ] Step 1: Copy "Visual richness" into `CLAUDE.md`; README dashboard section mentions summary row (sandbox data) and timeline; ADR `docs/adr/0013-dashboard-on-trama.md` (why vendored tarball from an unmerged Trama branch, the two read endpoints, what "today" means).
- [ ] Step 2: Before (main) and after screenshots at 390/1440 of payments list, payment detail, webhooks, API keys, sign-in → `docs/screenshots/u2/` (Playwright script under `e2e/screenshots.spec.ts` gated by `SCREENSHOTS=1`, like Trama's).
- [ ] Step 3: `npm run demo` re-records the dashboard GIF. Commit.
