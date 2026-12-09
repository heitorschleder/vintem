# P13 — Vintém dashboard Reports Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A Reports page in the Vintém merchant dashboard (volume per day, method mix, card approval and decline reasons, refunds) over a chosen date range; filters and CSV export on the Payments list; the dark mode toggle wired.

**Architecture:** The payments service gains `GET /payments/report` (two `GROUP BY` queries, days zero-filled in Java in the merchant's time zone), filters on `GET /payments` (`from`, `to`, `method`, `status`), and `GET /payments/export` (CSV streamed in keyset pages of 500 using the same filters). The dashboard renders the report with trama 0.3.0 charts inside one client component and proxies the export through a route handler that adds the session token.

**Tech Stack:** Java 21, Spring Boot 3, JdbcClient, Postgres 16, Testcontainers; Next.js 16, React 19, trama 0.3.0 (vendored tarball), Vitest, Playwright.

**Spec:** `docs/superpowers/plans/2026-11-29-roadmap-backlog.md`, item P13 (copied here):
> `vintem` dashboard analytics: a Reports page with volume per day (line), method mix Pix/card (donut), approval rate and decline reasons (bar), refunds; date range picker; CSV export of the payments list with the current filters. Backend: an aggregate endpoint in payments (SQL `GROUP BY`, indexed), tested with seeded data. Dark mode toggle wired. Depends: U8

## Global Constraints

- trama 0.3.0 is not merged yet (trama#3, U8). Vendor the tarball built from branch `u8-dark-mode-charts` and say so in the PR body.
- Money stays integer minor units end to end; the CSV writes decimals with a dot (`12.34`), no thousands separator.
- Dates shown and grouped in `DASHBOARD_TIME_ZONE` (default `America/Sao_Paulo`); the API takes `timeZone` as an IANA id.
- Report window: `from < to`, at most 92 days. List/export filters: same `from`/`to` rules, no max for export.
- Viewers (read-only role) may read reports and export; nothing here writes.
- No invented data: charts show only API data; empty ranges say so.
- UI copy in English; `docs/how-it-works.pt-BR.md` in Portuguese.
- Node 22 for local vitest/next build (`source ~/.nvm/nvm.sh && nvm use 22`).

## Review Focus

1. A payment created on one day and captured the next counts in the capture day's volume and the creation day's count (same rule as `/payments/summary`). Test in Task 1.
2. Day boundaries in São Paulo: a capture at 01:30 UTC belongs to the previous local day. Test in Task 1.
3. A description starting with `=`, `+`, `-` or `@` must not become a spreadsheet formula; commas, quotes and newlines must be escaped. Test in Task 2.
4. An `EXPIRED` status filter is derived (stored `PENDING`, `pix_expires_at <= now`), and `PENDING` must exclude expired charges. Test in Task 2.
5. A hand-edited URL (`from` after `to`, 400-day range, `method=foo`) shows a notice and the default range, not a crash. Test in Task 4.

---

### Task 1: `GET /payments/report`

**Files:**
- Create: `services/payments/src/main/java/dev/vintem/payments/payment/PaymentReport.java`, `.../payment/ReportRepository.java`
- Modify: `PaymentService.java` (method `report`), `PaymentController.java` (endpoint + `@Operation`)
- Test: `services/payments/src/test/java/dev/vintem/payments/payment/PaymentReportApiTest.java`

**Interfaces:**
- Produces JSON:
  ```
  { from, to, timeZone, currency,
    days: [{ date: "2026-12-01", paymentCount, volumeMinor, refundedMinor }],   // every local date in the window, zero-filled, ascending
    methods: [{ method: "PIX"|"CARD", paymentCount, volumeMinor }],             // both methods always present, PIX first
    cards: { approved, declined, declineReasons: [{ reason, count }] },         // reasons by count desc, then reason asc; null reason → "unknown"
    refunds: { count, amountMinor } }
  ```
- Query params: `from` (required), `to` (default now), `timeZone` (default `America/Sao_Paulo`), `currency` (default `BRL`).

- [ ] **Step 1: Failing tests** in `PaymentReportApiTest` (extend `PaymentsTestBase`, use `MutableClock` to place operations on different days):
  - `groupsByLocalDayAndZeroFills`: clock at `2026-12-01T15:00Z`, capture 1000; advance to `2026-12-03T01:30Z` (still Dec 2 in São Paulo), capture 500, refund 200 of it; report from `2026-12-01T03:00Z` to `2026-12-04T03:00Z` → days `2026-12-01` (count 1, volume 1000), `2026-12-02` (count 1, volume 500, refunded 200), `2026-12-03` zeros; 3 entries.
  - `countsByCreationAndMoneyByCompletion`: authorize card on day 1, capture on day 2 → day 1 count 1 volume 0; day 2 count 0 volume = amount.
  - `methodMixAndDeclineReasons`: 2 captured cards, 1 paid Pix (use existing `PaymentsApi` helpers), 2 declined `INSUFFICIENT_FUNDS`, 1 `DO_NOT_HONOR`; another merchant's payments ignored → methods PIX(1, pix amount) then CARD(5, card volume); cards approved 2 declined 3; reasons `[insufficient_funds:2, do_not_honor:1]`; refunds counts.
  - `theWindowMustBeValid`: missing `from`, `from == to`, 93 days, `timeZone=Mars/Base`, `currency=brl` → 400 validation problem.
- [ ] **Step 2:** `./gradlew :services:payments:test --tests '*PaymentReportApiTest'` → FAIL (404).
- [ ] **Step 3: Implement.** `ReportRepository` (package-private methods, `JdbcClient`):
  - `List<PaymentBucket> payments(UUID merchant, String currency, Instant from, Instant to, ZoneId zone)` — `SELECT (created_at AT TIME ZONE :tz)::date AS day, method, status = 'DECLINED' AS declined, decline_reason, count(*) ... GROUP BY 1,2,3,4` (uses index `payment_merchant_recent`).
  - `List<OperationBucket> operations(...)` — succeeded operations joined to payment, `GROUP BY (o.completed_at AT TIME ZONE :tz)::date, p.method, o.type` with `sum(amount_minor)`, `count(*)` (uses `payment_operation_succeeded_completed`).
  - `PaymentService.report(Merchant, Instant from, Instant to, String timeZone, String currency)` validates (reuse the summary checks; 92-day max; `ZoneId.of` failure → validation "timeZone must be an IANA time zone"), then folds the buckets into `PaymentReport` records.
- [ ] **Step 4:** Run the test class → PASS.
- [ ] **Step 5:** Commit `payments: GET /payments/report, daily totals, method mix and decline reasons`.

### Task 2: list filters and `GET /payments/export`

**Files:**
- Create: `.../payment/PaymentFilter.java` (record `from, to, method, status` + `validate(Instant now)`), `.../payment/PaymentCsv.java` (header + row + escaping)
- Modify: `PaymentRepository.page` (filter SQL), `PaymentService.list`, `PaymentController` (`list` params, `export` with `StreamingResponseBody`)
- Test: `PaymentListFilterApiTest.java`, `PaymentCsvTest.java` (unit), `PaymentExportApiTest.java`

**Interfaces:**
- `GET /payments?limit&startingAfter&from&to&method&status` — `method` ∈ CARD|PIX, `status` ∈ any `PaymentStatus`; unknown values → 400.
- `GET /payments/export?from&to&method&status` → `text/csv; charset=utf-8`, header row:
  `id,created_at,method,status,amount,captured,refunded,currency,description,card_last4,decline_reason,pix_txid`; newest first; `created_at` ISO-8601 UTC; status as the API shows it (EXPIRED derived).

- [ ] **Step 1: Failing tests.**
  - `PaymentCsvTest`: `"a,b"` → `"\"a,b\""`; `say "hi"` → `"say ""hi"""`; line break quoted; `=SUM(A1)` → `"'=SUM(A1)"` (also `+`, `-`, `@`); amount 1234 → `12.34`, 5 → `0.05`.
  - `PaymentListFilterApiTest`: method=PIX returns only Pix; `from`/`to` window excludes others; status=DECLINED; status=EXPIRED returns a Pix charge past expiry and status=PENDING does not (advance `MutableClock` past `pix_expires_at`); pagination with `startingAfter` keeps the filter (3 matches, limit 2 → 2 + hasMore, then 1); `method=foo` → 400.
  - `PaymentExportApiTest`: 3 payments + 1 other merchant → 4 lines (header + 3), content type `text/csv`, honours `method`; 1 201 payments not needed — instead set the page size via a package-private constant and test 3 rows with page size 2 if the constant is injectable; otherwise cover keyset paging through the list test.
- [ ] **Step 2:** Run → FAIL.
- [ ] **Step 3: Implement.** One parameterised `page(UUID merchant, PaymentFilter filter, Payment startingAfter, int limit, Instant now)` builds the WHERE from optional clauses (`created_at >= :from`, `< :to`, `method = :method`, status: `EXPIRED` → `status = 'PENDING' AND pix_expires_at <= :now`, `PENDING` → `status = 'PENDING' AND pix_expires_at > :now`, else `status = :status`). Export loops `page(..., 500)` with the last row as cursor, writing each page and flushing.
- [ ] **Step 4:** Run → PASS. Full `./gradlew build` green.
- [ ] **Step 5:** Commit `payments: list filters and CSV export`.

### Task 3: trama 0.3.0 and the color scheme toggle

**Files:** `apps/dashboard/package.json`, `package-lock.json`, `vendor/heitorschleder-trama-0.3.0.tgz` (replaces 0.2.0), `app/layout.tsx`, `app/(app)/layout.tsx`, `app/(app)/shell.module.css`, `app/login/page.tsx` (toggle not needed there; it follows the OS / stored choice through the head script).

- [ ] **Step 1:** In `~/projects/portfolio/trama` on `u8-dark-mode-charts`: `npm run vendor -- ../vintem/apps/dashboard`; in the dashboard `npm install ./vendor/heitorschleder-trama-0.3.0.tgz`.
- [ ] **Step 2:** Root layout: `<html lang="en" suppressHydrationWarning>` + `<head><script dangerouslySetInnerHTML={{ __html: colorSchemeScript }} /></head>`. Sidebar account block: `<ColorSchemeToggle label="Theme" />` above Sign out.
- [ ] **Step 3:** Check the dashboard's own CSS modules use only tokens (no literal colours) so dark mode holds; fix any that do not.
- [ ] **Step 4:** `npm run lint && npm run typecheck && npm test && npm run build` green.
- [ ] **Step 5:** Commit `dashboard: trama 0.3.0, dark mode toggle`.

### Task 4: dashboard date range and report helpers

**Files:**
- Modify: `apps/dashboard/lib/summary.ts` (extract `startOfDay(date: string, timeZone: string): Date` from `startOfToday`; export `approvalRate(approved: number, declined: number): number | null` used by `summaryFigures`)
- Create: `apps/dashboard/lib/range.ts`, `lib/range.test.ts`, `lib/report.ts`, `lib/report.test.ts`
- Modify: `lib/types.ts` (`PaymentReport` matching Task 1)

**Interfaces:**
- `type DateRange = { from: string; to: string }` (local `YYYY-MM-DD`, `to` inclusive).
- `parseRange(params: { from?: string; to?: string }, today: string, maxDays = 92): { range: DateRange; problem: string | null }` — default last 30 days ending today; invalid → default + problem text (`"The end date is before the start date."`, `"Pick at most 92 days."`, `"Dates must look like 2026-12-31."`).
- `rangeInstants(range: DateRange, timeZone: string): { from: Date; to: Date }` — `to` = start of the day after `range.to`.
- `todayIn(now: Date, timeZone: string): string`.
- `PRESETS = [7, 30, 90]` and `presetRange(days, today): DateRange`.
- `declineReasonLabel(reason: string): string` — `insufficient_funds` "Insufficient funds", `do_not_honor` "Do not honor", `expired_card` "Expired card", `risk_declined` "Blocked by risk rules", `unknown` "No reason given", else the reason with `_` → space, first letter capital.
- `dayLabel(date: string): string` → `"1 Dec"`.
- `paymentFilters(params)` → validated `{ from?, to?, method?, status? }` and `toQuery(filters, timeZone): URLSearchParams` for the API (dates → instants).

- [ ] **Step 1:** Tests for each function, including Review Focus 5 inputs and a DST-free São Paulo boundary (`rangeInstants({from:"2026-12-01",to:"2026-12-01"})` → `03:00Z` to next day `03:00Z`). Existing `summary.test.ts` must still pass.
- [ ] **Step 2:** `npx vitest run lib` → FAIL. **Step 3:** implement. **Step 4:** PASS.
- [ ] **Step 5:** Commit `dashboard: date ranges and report helpers`.

### Task 5: Reports page

**Files:**
- Create: `app/(app)/reports/page.tsx` (server), `ReportCharts.tsx` (client; builds chart props and formatters), `RangePicker.tsx` (GET form: two `<input type="date">`, Apply button, preset links), `reports.module.css`
- Modify: `app/(app)/NavLinks.tsx` (add `{ href: "/reports", label: "Reports", icon: ChartLine }` after Payments)

Layout: PageHeader "Reports" with description "Money received, card approvals and refunds per day, in <time zone city> time."; RangePicker; problem Notice when the URL was invalid; StatCard row (Received, Payments, Card approval, Refunded — with notes like the Payments summary row); LineChart "Received per day" (series Received, Refunded; `formatMinor` values, compact ticks); a two-column row (stacks under 900 px): Donut "Method mix" (received volume by Pix/Card) and BarChart horizontal "Card decline reasons"; EmptyState with `ChartLine` icon when the range has no payments and no operations ("No payments between 1 Dec and 30 Dec. Pick another range, or create payments through the API."). Payments service unavailable → existing error boundary; other `ApiError` → Notice like the Payments page. Loading via the existing `(app)/loading.tsx`.

- [ ] **Step 1:** Lint/typecheck/build green; manual check against the running stack. (Page logic sits in Task 4 helpers, which are unit tested; the page is covered by e2e in Task 7.)
- [ ] **Step 2:** Commit `dashboard: Reports page`.

### Task 6: Payments filters and CSV export

**Files:**
- Create: `app/(app)/payments/Filters.tsx` (GET form: From, To, Method select All/Pix/Card, Status select All + statuses, Apply, Clear link, "Export CSV" link to `/payments/export?<current params>` with `Download` icon), `app/(app)/payments/export/route.ts`, `route.test.ts`
- Modify: `app/(app)/payments/page.tsx` (read filters, pass to API, keep them in the Pager's links; summary row only when no filter and first page; filtered empty state "No payments match these filters." with Clear link), `lib/api.ts` (export a `sessionFetch(path)` returning the raw `Response`, or reuse `requireSessionToken` in the route)

**Interfaces:**
- `GET /payments/export` (dashboard) → streams the API body with `Content-Type: text/csv; charset=utf-8` and `Content-Disposition: attachment; filename="vintem-payments-<from|all>-<to|today>.csv"`; no session → 303 to `/login`; invalid filters → 400 text; API failure → 502 text "The payments service did not answer. Try again in a minute."

- [ ] **Step 1: Failing route tests** (mock `next/headers` cookies like `actions.test.ts`; local HTTP server as payments API like `payments-client.test.ts`): passes filters as instants; sets the filename; forwards CSV bytes; no cookie → 303; 503 upstream → 502.
- [ ] **Step 2:** FAIL. **Step 3:** implement. **Step 4:** PASS; lint, typecheck, build.
- [ ] **Step 5:** Commit `dashboard: payment filters and CSV export`.

### Task 7: e2e, screenshots, docs

**Files:**
- Create: `apps/dashboard/e2e/reports.spec.ts`
- Modify: `e2e/screenshots.spec.ts` (Reports light + dark, Payments filtered, 390 and 1440), README (Reports, filters/export, API table rows for `/payments/report` and `/payments/export`, screenshots), `docs/adr/0022-reports-and-csv-export.md`, `docs/how-it-works.pt-BR.md` (section on the report queries and the CSV), `docs/plans/` copy of this plan.

- [ ] **Step 1:** `reports.spec.ts` against the compose stack: new merchant; 2 captured cards, 1 declined (insufficient funds), 1 paid Pix → Reports shows "75%" approval, the decline reasons table has "Insufficient funds 1", the method mix table has Pix and Card; Payments filter Method=Pix shows 1 row; Export CSV download has header + 1 line for that filter; theme toggle Dark sets `data-color-scheme="dark"` and survives a reload.
- [ ] **Step 2:** `docker compose up -d --build` (vintem was down; stop it after), `npx playwright test` green, screenshots inspected.
- [ ] **Step 3:** Docs. Commit `docs: reports, CSV export, ADR 0022`.
