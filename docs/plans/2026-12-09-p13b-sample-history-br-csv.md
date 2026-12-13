# P13b — Sample payment history and Brazilian CSV Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A fresh Vintém stack shows 30–90 days of randomized, ledger-consistent sample payments (labelled "Sample data"), and the payments CSV follows the Brazilian spreadsheet format; plus the two P13 reviewer minors.

**Architecture:** The ledger accepts an optional `occurredAt` on a journal entry, only when `vintem.ledger.backdated-entries=true` (compose sets it; the default is off). Payments gets a `sample` package: a pure, seeded generator (`SampleHistoryPlan`) and a writer (`SampleHistoryService`) that, per planned payment in date order, posts the ledger entries with `occurredAt` (same descriptions and postings as `OperationCompleter`, through a shared `LedgerEntries` helper) and inserts the payment and its SUCCEEDED operations with the same timestamps. History is only created for a merchant with no payments yet, so its ledger statement stays in date order; it is recorded in `sample_history` (seed, window) and is resumable with deterministic ids. Compose runs it at startup for the sample merchant; `POST /sample-history` lets `./demo seed` ask for it and print the seed. No outbox events or webhooks are written for history.

**Tech Stack:** Java 21 / Spring Boot 3 (ledger, payments), Next.js dashboard (Vitest, Playwright), Python (vitrine).

**Spec:** `docs/superpowers/plans/2026-11-29-roadmap-backlog.md`, item P13b; owner decisions in `logs/journal.md` (2026-12-09 · Owner answers).

## Global Constraints

- Money is integer minor units (`long`), never floating point; the ledger balances to zero.
- Sample data is generated, labelled as sample in UI and README, never presented as real (DESIGN-RULES "Seed data").
- Randomized per run with a seeded RNG; the seed is printed so a run can be reproduced.
- CSV: `;` separator, comma decimals, `dd/mm/aaaa` dates, BOM kept, formula guard kept.
- Public text in English; `docs/how-it-works.pt-BR.md` in Portuguese.
- Commits end with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.

## Review Focus

- Payments restarted with history already written → no second history (startup is a no-op; test in Task 3).
- Generation interrupted half-way (ledger down) → a rerun resumes with the stored seed, the ledger replays the posted entries, totals still equal the ledger (test in Task 3).
- Merchant that already has payments asks for history → 409 problem `sample-history-unavailable`, nothing written (test in Task 3).
- Ledger with backdating off receives `occurredAt` → 422, nothing posted (test in Task 1); `occurredAt` in the future → 422.
- A description containing `;` in the CSV → quoted, so columns don't shift (test in Task 4).

---

### Task 1: Ledger backdated entries (`occurredAt`)

**Files:**
- Create: `services/ledger/src/main/resources/db/migration/V2__entry_recorded_at.sql` — `ALTER TABLE journal_entry ADD COLUMN recorded_at TIMESTAMPTZ NOT NULL DEFAULT now();` (comment: `created_at` is when the entry took effect, `recorded_at` when it was written).
- Modify: `JournalEntryRequest` (add `Instant occurredAt`, nullable), `PostingService` (check flag and `occurredAt <= now`; pass to `claim`; include `occurredAt` in `fingerprint` when non-null), `JournalEntryRepository.claim` (`created_at = COALESCE(:occurredAt, now())`), `LedgerException` (validation messages), `application.yml` (`vintem.ledger.backdated-entries: ${LEDGER_BACKDATED_ENTRIES:false}`).
- Test: `services/ledger/src/test/java/dev/vintem/ledger/entry/BackdatedEntryTest.java`

- [ ] Tests (flag on via test property): `backdatedEntryTakesOccurredAtAsItsDate` (statement line `createdAt` equals the given instant), `replayWithSameOccurredAtReturnsSameEntry`, `futureOccurredAtIsRejected` (422), and in a second class with the flag off `occurredAtIsRejectedWhenBackdatingIsOff` (422, no entry written).
- [ ] Run `./gradlew :services:ledger:test --tests '*Backdated*'` → FAIL; implement; → PASS; full ledger tests green.
- [ ] Commit `Ledger: backdated entries for the sandbox (occurredAt)`.

### Task 2: Payments — shared ledger entry shape, client `occurredAt`, sample history plan

**Files:**
- Create: `payments/.../payment/LedgerEntries.java` — `static String describe(PaymentOperation, Payment, Function<UUID,String> merchantName)` and `static List<LedgerPosting> postings(PaymentOperation, Payment, LedgerProperties)`, moved out of `OperationCompleter` (which now calls them).
- Modify: `LedgerClient.post(key, description, postings)` delegates to new `post(key, description, postings, Instant occurredAt)` (field omitted when null).
- Create: `payments/.../sample/SampleHistoryPlan.java` — `static SampleHistoryPlan generate(long seed, LocalDate firstDay, LocalDate lastDay, ZoneId zone)`, `static int daysFor(long seed)` (30–90), records `PlannedPayment(UUID id, PaymentMethod method, PaymentStatus status, long amountMinor, String description, String cardLast4, String declineReason, Instant createdAt, Instant pixExpiresAt, List<PlannedOperation> operations)` and `PlannedOperation(UUID id, PaymentOperation.Type type, long amountMinor, Instant at)`; `List<PlannedPayment> payments()` sorted by time.
  - RNG `java.util.SplittableRandom(seed)`; ids `UUID.nameUUIDFromBytes("sample:"+seed+":"+n+":"+role)`.
  - Per day: base volume 14 × weekday factor (Mon .8, Tue .9, Wed 1, Thu 1, Fri 1.3, Sat 1.5, Sun .6) × slow growth (0.85 → 1.15 across the window) × noise (0.7–1.3), rounded.
  - Times 07:00–20:00 local with morning and late-afternoon peaks; amounts R$ 6,00–R$ 180,00 skewed low, in 10-cent steps (`long`).
  - Pix 55 % (9 of 10 paid 1–15 min later, else expired after 30 min), card 45 % (8 % declined: `do_not_honor`, `insufficient_funds`, `expired_card`, `risk_declined`; 2 % voided; rest captured 0–20 min later, last4 `1111`/`4242`/`5100`).
  - 4 % of captured/paid get one refund (half full, half partial) 1 h–3 days later, only if before `lastDay` end.
  - Descriptions `Counter sale NNNN (sample)`.
- Test: `payments/src/test/java/dev/vintem/payments/sample/SampleHistoryPlanTest.java` (plain JUnit): `sameSeedSamePlan`, `differentSeedsDiffer`, `daysBetween30And90`, `everythingInsideTheWindowAndOrdered` (all payments and ops in [firstDay 00:00, lastDay+1 00:00), ops after creation), `refundsNeverExceedCaptured`, `saturdaysBusierThanSundays` (fixed seed, 90 days), `mixesMethodsDeclinesRefundsAndExpiredPix`.
- [ ] Write tests → FAIL → implement → PASS; existing `OperationCompleter` tests stay green.
- [ ] Commit `Payments: seeded sample history plan`.

### Task 3: Payments — writing the history (startup, API, merchant flag)

**Files:**
- Create: `db/payments/V15__sample_history.sql` (V14 is taken by P14, vintem#26) — `sample_history(merchant_id UUID PK REFERENCES merchant, seed BIGINT, first_day DATE, last_day DATE, time_zone TEXT, payments INT, created_at, completed_at TIMESTAMPTZ NULL)`. (Rename to the next free version if main has moved on.)
- Create: `sample/SampleHistoryProperties.java` (`vintem.payments.sample-history.enabled` default false, `startup-merchant` UUID nullable, `time-zone` default `America/Sao_Paulo`), `sample/SampleHistoryService.java` — `Summary create(Merchant, Long seed, Integer days)` (returns existing when complete; resumes when incomplete; 409 `sample-history-unavailable` when the merchant has payments and no history row), `Optional<Summary> find(UUID merchantId)`; `sample/SampleHistoryController.java` — `POST /sample-history` (body `{seed?, days?}`, 201 new / 200 existing, OWNER or API key; viewers get the existing 403 from the filter) and `GET /sample-history` (404 when none); `sample/SampleHistoryStartup.java` (`ApplicationRunner`, logs `Sample history for <merchant>: N days, M payments, seed S (reproduce: VINTEM_SAMPLE_HISTORY_SEED=S)`; ledger errors are logged, not fatal). Beans exist only when enabled (`@ConditionalOnProperty`).
- Modify: `MerchantController.MerchantView` gains `SampleData sampleData` (`firstDay`, `lastDay`, `seed`; null when none) — read through a small repository query so it works when the feature is off.
- Writer per payment: post each operation `LedgerClient.post("payments:"+op.id, LedgerEntries.describe(..), LedgerEntries.postings(..), op.at)`, then one transaction inserting payment (final status, captured, refunded, `updated_at` = last op time) and operations (`SUCCEEDED`, `ledger_entry_id`, `created_at = completed_at = at`) with `ON CONFLICT (id) DO NOTHING`; Pix gets a txid derived from the payment id and a real `BrCode.payload`; card payments get no fingerprint and no risk. Mark `completed_at` at the end. Window: the `days` local days before today in the configured zone.
- Compose: ledger `LEDGER_BACKDATED_ENTRIES: "true"`; payments `VINTEM_PAYMENTS_SAMPLE_HISTORY_ENABLED: "true"`, `..._STARTUP_MERCHANT: 00000000-0000-4000-a000-000000000001`, `VINTEM_PAYMENTS_SAMPLE_HISTORY_SEED: ${VINTEM_SAMPLE_HISTORY_SEED:-}`.
- Tests: `PaymentsTestBase` starts the ledger with `--vintem.ledger.backdated-entries=true`; `sample/SampleHistoryApiTest` (new merchant per test, feature enabled through a property on the existing base config — do not add a new Spring context beyond one, connection limit):
  - `reportTotalsEqualTheLedger`: POST with seed 42 and 45 days → report over the window: Σ volume − Σ refunded == ledger balance of the merchant account; Σ paymentCount == summary.payments.
  - `ledgerStatementIsInDateOrder`: merchant account postings newest-first have non-increasing `createdAt`.
  - `twoRunsDiffer`: two merchants, no seed → different seeds and different totals.
  - `secondCallReturnsTheExistingHistory` (200, same seed, nothing new).
  - `merchantWithPaymentsGets409`.
  - `resumesAfterLedgerOutage`: ledger refusal mid-way (point the client at a dead port for the first call via existing `LedgerOutageTest.Outage` pattern, or a test-only failing `LedgerClient` spy) → incomplete row; second call completes; totals equal ledger.
  - `merchantViewShowsSampleData`.
- [ ] Tests → FAIL → implement → PASS; regenerate `docs/openapi/payments.json` (`./gradlew :services:payments:updateOpenApi`); `./gradlew build` green.
- [ ] Commit `Payments: sample history on startup and POST /sample-history`.

### Task 4: Brazilian CSV

**Files:** `payment/PaymentCsv.java`, `PaymentController.export` (new `timeZone` param, default `America/Sao_Paulo`, validated like the report), dashboard `lib/filters.ts` `apiQuery` already sends `timeZone`? (check; send it), `PaymentCsvTest`, `PaymentExportApiTest`, dashboard e2e `reports.spec.ts`/export test expectations, README CSV section.
- Format: header `id;created_at;method;status;amount;captured;refunded;currency;description;card_last4;decline_reason;pix_txid`; `created_at` as `dd/MM/yyyy HH:mm:ss` in the zone; amounts `1234,50` (no thousands separator); quote a field containing `;`, `"`, CR or LF; formula guard and BOM unchanged.
- Tests: `amountsUseCommaDecimals` (`123450` → `1234,50`, `5` → `0,05`), `datesAreLocalBrazilian` (`2026-12-08T02:30:00Z` in São Paulo → `07/12/2026 23:30:00`), `semicolonInDescriptionIsQuoted`, `commaNoLongerForcesQuotes`, `formulaGuardKept`; export API test asserts header with `;` and BOM.
- [ ] Tests → FAIL → implement → PASS. Commit `CSV export in the Brazilian format`.

### Task 5: Dashboard — sample data label, export message, integer ticks

**Files:** `apps/dashboard/lib/types.ts` (`Merchant.sampleData`), `app/(app)/layout.tsx` (a "Sample data" `StatusBadge` tone `info` beside the Sandbox tag when `sampleData` is set, with a visually hidden/`title` explanation: "Payments from <first> to <last> were generated for the demo (seed S)"), `app/(app)/reports/page.tsx` (a `Notice tone="info"` above the figures when the range overlaps the sample window: "Includes sample data generated for the demo: <first> – <last>."), `lib/export.ts:27` (message: "Some filters in the address are not valid. Go back to Payments and pick them again."), `ReportCharts.tsx` (count `tickFormat` that labels whole numbers only: `Number.isInteger(v) ? count(v) : ""`), `lib/report.ts` helper `sampleOverlap(range, sampleData): boolean`.
- Tests (Vitest): `export.test.ts` invalid filter → 400 with the new text; `report.test.ts` `sampleOverlap` cases; a `countTick` unit (move to `lib/report.ts`: `countTick(0.5) === ""`, `countTick(2) === "2"`).
- [ ] Tests → FAIL → implement → PASS; `npm run lint && npm run typecheck && npx vitest run && next build` (Node 22).
- [ ] Commit `Dashboard: sample data label, export message, whole-number ticks`.

### Task 6: vitrine `./demo seed` (separate repo, separate PR)

**Files:** `vitrine/seed.py` (`seed_pay` first calls `POST {PAYMENTS}/sample-history` with `VINTEM_AUTH` and returns a line `Vintém: sample history <first>–<last>, N payments (seed S)` before the live payments; 404 → line `Vintém: sample history is off in this stack`; 409 → line `Vintém: no sample history (the merchant already had payments)`), `tests/test_seed.py`, README.
- Tests: fake `call` returning 201/200/404/409 → expected lines; existing seed tests updated for the extra call.
- [ ] `pytest` and `ruff` green. Commit; PR `[P13b] ./demo seed reports Vintém's sample history`, body links vintem PR.

### Task 7: Docs, screenshots, GIF

- vintem README: "Sample data" section (what is generated, seed, `VINTEM_SAMPLE_HISTORY_SEED`, how to start without it), CSV format text, ADR `docs/adr/0024-sample-history.md` (why backdating lives behind a ledger flag, why history only before the first payment, why no webhooks), `docs/how-it-works.pt-BR.md` section.
- Re-take the Reports screenshots/GIF the way P13 did (Playwright screenshot spec, `scripts/demo-gif.sh`) against a fresh stack with a fixed seed; inspect at 390 and 1440 px, light and dark.
- [ ] Commit `Docs and Reports screenshots with sample history`.
