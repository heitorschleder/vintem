# 0017 — Payments and wallet delete what they no longer need after 24 hours

- Status: accepted
- Date: 2026-12-01

## Context and problem

Three tables grew forever:

- `idempotency_record` in payments keeps the response of every `Idempotency-Key`. The load test adds
  thousands of rows per run.
- `outbox_message` in payments keeps every event after it reaches Kafka (ADR 0015 left retention off).
- `sign_in_throttle` in wallet gets one row for every CPF ever typed at sign-in, including unknown ones,
  and since P6F a successful sign-in keeps the row instead of deleting it.

The outbox starter has a cleanup job, but it deletes from `idempotency_record` by age whatever the status.
In payments a record can stay `IN_PROGRESS` for as long as its operation is pending (ADR 0004). Deleting
it would let a retry with the same key start a second operation.

## Decision

- **Payments has its own `RetentionJob`.** Every hour it deletes `DONE` idempotency records created more
  than 24 hours ago, and outbox rows published more than 24 hours ago. `IN_PROGRESS` records and
  unpublished outbox rows are never deleted, whatever their age: Kafka down for a day loses nothing.
  Settings: `vintem.payments.retention.idempotency`, `.outbox`, `.interval` and `.batch-size`. The
  starter's cleanup stays off, and `reliability.idempotency.retention` must stay unset.
- **Wallet has `SignInThrottleCleanup`.** Every hour it deletes rows that are not locked and whose last
  failure is more than 24 hours old (`vintem.wallet.throttle-retention.idle`). A new column,
  `last_failed_at`, records the last failure. Rows that never failed (left by successful sign-ins) are
  deleted on the next run. The migration sets `last_failed_at` to the upgrade time on rows that count
  failures or are locked, so the first run does not reset live counters.
- **Deletes run in batches** of 1000 rows (configurable), each its own statement and transaction, until
  a batch comes back short. The first run after a load test does not hold one long delete.
- **Indexes for the jobs.** `idempotency_record (created_at) WHERE status = 'DONE'` and
  `outbox_message (published_at) WHERE published_at IS NOT NULL`. `QueryPlanTest` checks both.
- **The cutoff comes from the application clock**, as do `last_failed_at` and `locked_until`, so tests
  move the clock forward instead of editing timestamps.
- **A throttle row in use is safe.** The delete re-checks its conditions on the row itself, not only in the
  subquery that picked it. When a sign-in holds the row (`SELECT … FOR UPDATE`) and records a failure,
  the waiting delete sees the new `last_failed_at` and skips it. `SignInThrottleCleanupTest` reproduces
  that race.

## Consequences

- An `Idempotency-Key` reused more than 24 hours after its first request is a new request. Clients must
  not retry with the same key after that.
- Webhook deliveries keep their own rows (`webhook_delivery`); they are not part of this job.
- A CPF whose throttle row was deleted starts again at zero failures. That only happens after a day with
  no failure, so the 5-failure lockout still holds within any day.
- One more scheduled job in payments: the scheduling pool goes from 2 to 3 threads, so a long delete
  never delays the operation resumer or the webhook dispatcher.
