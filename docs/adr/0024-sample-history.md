# 0024 - Sample history: backdated ledger entries behind a sandbox flag

- Status: proposed
- Date: 2026-12-13

## Context and problem

A fresh stack had a handful of payments made today, so the Reports page (ADR 0022) showed one bar
and an empty line. The owner asked for 30 to 90 days of plausible history, random on every run,
labelled as sample data, with the ledger consistent: Reports, the balance and the ledger statement
must agree. Payments made through the API always carry today's date, and the ledger stamps every
journal entry with `now()`.

## Considered options

1. Insert payments with past dates straight into the payments database and skip the ledger. The
   charts fill up, but the merchant's balance and statement disagree with Reports. Rejected: the
   ledger is the source of truth for money.
2. Shift the clock of the whole stack (a sandbox clock service). Touches every service and every
   test that reads the time. Too wide for demo data.
3. Let the ledger accept an `occurredAt` on a journal entry, only when a sandbox flag allows it, and
   write the history through it. Chosen.

## Decision

- **Ledger.** `POST /journal-entries` takes an optional `occurredAt`. With
  `vintem.ledger.backdated-entries=true` (compose sets `LEDGER_BACKDATED_ENTRIES=true`; the default
  is off) the entry's `created_at` is that instant; otherwise the field is refused with `422`, and a
  future instant is always refused. A new `recorded_at` column keeps when the row was written.
  `occurredAt` is part of the idempotency fingerprint, so a replay with another date is a conflict.
  With the flag turned off, even a replay of an entry that was backdated earlier is refused (`422`).
- **Payments.** A pure generator (`SampleHistoryPlan`) turns a seed into payments and operations:
  daily volume with a weekday pattern and slow growth, Pix and card mix, declines with reasons,
  expired Pix charges, voids and a few refunds, all in integer cents. `SampleHistoryService` posts
  each operation to the ledger with its `occurredAt` (same descriptions and postings as live
  payments, through `LedgerEntries`) and then inserts the payment and its operations with the same
  timestamps, all in date order (payments that move no money are stored at their creation time). Ids
  derive from the merchant and the seed, so a run cut short (ledger down) resumes from the stored
  seed: the ledger replays what it already has and the inserts skip existing rows. A resume that finds
  a live payment refuses with `409`, like a first run.
- **Ready only after the history.** Payments writes the startup history in an `ApplicationRunner`;
  the readiness probe turns `UP` only after it, and compose's healthcheck reads
  `/actuator/health/readiness`, so the dashboard and wallet do not open on a half-written history.
- **Only before the first payment.** A merchant that already has payments gets `409
  sample-history-unavailable`. Backdated entries written after live ones would put the ledger
  statement out of date order.
  This covers the merchant's own account. The shared Pix and card clearing accounts belong to every
  merchant, so a history written after another merchant's live payments lands out of date order on
  their statements. Nobody reads those statements by date in the sandbox, so this is accepted.
- **No outbox events, no webhooks.** History is not news: a merchant's endpoint should not receive
  hundreds of `payment.*` events for things that did not happen.
- **Seeded and printed.** The seed (below 2^53, safe in JSON numbers) is stored in `sample_history`,
  logged at startup and shown in the dashboard's "Sample data" badge. `VINTEM_SAMPLE_HISTORY_SEED`
  reproduces a run.

## Consequences

- The ledger now has a path that writes the past. It is off unless configured, and the payments
  side is off too (`PAYMENTS_SAMPLE_HISTORY`), so production-like settings cannot use it by accident.
- Reports, the balance and the statement agree for sample data; the API test
  `reportTotalsEqualTheLedger` checks it.
- Webhook delivery logs and the outbox show nothing for sample payments, which is the intent.
