# 0022 - Reports from two grouped queries; CSV export streamed in keyset pages

- Status: proposed
- Date: 2026-12-08

## Context and problem

Merchants had today's figures on the payments page (`GET /payments/summary`, ADR 0010) and a list
with no filters. They asked for a Reports page over a date range (money per day, method mix, card
approval and decline reasons, refunds) and for the payments list as a CSV with the filters on
screen. The charts come from Trama 0.3.0 (its ADR 0004).

## Considered options

1. Compute the report in the dashboard by paging through `GET /payments`. Ninety days of a busy
   merchant is thousands of rows over HTTP, and money by capture day needs every operation too.
2. A reporting table updated by a consumer of payment events. Correct and fast, but one more moving
   part, a backfill, and lag the summary row does not have.
3. Group in SQL at request time, on the indexes that already exist. Chosen.

## Decision

- **`GET /payments/report`** runs two `GROUP BY` queries and folds them in Java:
  - payments created in the window, grouped by local day, method, declined or not and decline reason,
    through `payment_merchant_recent (merchant_id, created_at DESC, id DESC)`;
  - succeeded operations completed in the window, grouped by local day, payment method and type, through
    `payment_operation_succeeded_completed (completed_at) WHERE status = 'SUCCEEDED'`.

  The rules are the summary's: counts by creation time, money by the time it moved. A card authorized
  on Monday and captured on Tuesday counts on Monday and brings money on Tuesday.
- **Days are local.** The caller sends `timeZone` (the dashboard sends `DASHBOARD_TIME_ZONE`) and
  Postgres groups with `AT TIME ZONE`. Only region ids are accepted: Postgres reads a bare `+03:00`
  with the POSIX sign, the opposite of Java, so an offset would shift every day silently. Every date
  of the window is listed with zeros, so a chart never joins two days across a gap that is really zero.
- **At most 92 local days** per report (a quarter), against 31 elapsed days for the summary; across a
  daylight saving change 92 days can last 92 days and an hour. `CET`, `EET` and similar names are
  refused too: Postgres reads them as fixed abbreviations, Java as zones with summer time.
- **Filters on `GET /payments`**: `from`, `to`, `method`, `status`. `status` is the status the API
  shows, so `EXPIRED` finds stored `PENDING` charges past their expiry and `PENDING` leaves them out.
  The cursor keeps working with filters, because it is the same keyset `(created_at, id)`.
- **`GET /payments/export`** writes the same filtered list as CSV. It reads pages of 500 with the list
  query and writes each one before reading the next (`StreamingResponseBody`), so no transaction or
  database cursor stays open while a slow client downloads, and memory stays flat. Statuses are read
  at one instant for the whole file. Merchant text that starts like a formula (`=`, `+`, `-`, `@`, tab,
  carriage return) gets a leading `'`, so a spreadsheet shows it instead of running it. The file starts
  with a UTF-8 byte order mark, so spreadsheet apps read accented descriptions correctly. Async
  requests have no timeout (`spring.mvc.async.request-timeout: -1`): Tomcat's 30 s default would cut a
  long download short after the 200 was already sent.
- **The dashboard** keeps every filter in the address (GET forms), so a report or a filtered list can be
  bookmarked and the export link carries the same filters. Its export route streams the API's body
  through without buffering, with the session token added server-side.

## Consequences

- The operations query reads every merchant's succeeded operations in the window and then joins to
  the payment; on a large shared database it would want `merchant_id` on `payment_operation` or a
  reporting table (option 2). For the sandbox the partial index is enough.
- A capture that is still `PENDING` when the report runs is not counted until it succeeds, the same as
  the ledger.
- No comparison with the previous period yet: the API would need a second window; the UI has a place
  for it (`StatCard` deltas).
