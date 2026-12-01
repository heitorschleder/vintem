# P9 — Vintém retention Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Payments deletes finished idempotency keys and published outbox rows older than 24 h, and wallet deletes idle `sign_in_throttle` rows, each from a scheduled, configurable job tested with a controlled clock.

**Architecture:** One `RetentionJob` per service, scheduled on the service's own `@EnableScheduling` pool (off in tests, which call it directly with the shared `MutableClock`). Deletes run in batches so a backlog from a load test never holds one long statement. The starter's cleanup stays off in payments: it deletes from `idempotency_record` by age regardless of status, and payments' table keeps rows of pending operations (ADR 0015).

**Tech Stack:** Java 21, Spring Boot 3, JdbcClient, Flyway, Testcontainers Postgres 16.

**Spec:** `docs/superpowers/plans/2026-11-29-roadmap-backlog.md` item P9.

## Global Constraints

- Java 21, Spring Boot 3.x, Gradle Kotlin DSL, Postgres 16, migrations via Flyway.
- Every commit ends with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.
- Public text in English; `docs/how-it-works.pt-BR.md` in Portuguese.

## Review Focus

- An idempotency record still `IN_PROGRESS` (operation pending through a ledger outage) older than 24 h → kept; deleting it would let a retry start a second operation.
- Unpublished outbox rows of any age → kept (Kafka down for a day must not lose events).
- A key whose record was pruned → a retry is a new request (documented), not a 500.
- Pruning a throttle row while a sign-in holds it → no lost failure count, no error (DELETE re-checks the row after the lock; a sign-in that recorded a failure moves `last_failed_at`, so the row no longer matches).
- Existing throttle rows with failures but no `last_failed_at` (pre-migration) → backfilled to the migration time, so the upgrade does not wipe live counters.

---

### Task 1: Payments retention job

**Files:**
- Create: `services/payments/src/main/resources/db/payments/V10__retention_indexes.sql`
- Create: `services/payments/src/main/java/dev/vintem/payments/retention/RetentionJob.java`
- Create: `services/payments/src/main/java/dev/vintem/payments/retention/RetentionProperties.java`
- Modify: `services/payments/src/main/resources/payments.yml` (retention block, pool size 3, cleanup comment)
- Test: `services/payments/src/test/java/dev/vintem/payments/retention/RetentionJobTest.java`, `QueryPlanTest.java`

**Interfaces:**
- `@ConfigurationProperties("vintem.payments.retention") record RetentionProperties(Duration idempotency, Duration outbox, Duration interval, int batchSize)`; defaults in yml: 24h, 24h, 1h, 1000. Null/zero disables that table? No: both required positive (fail at startup).
- `RetentionJob.run()` `@Scheduled(fixedDelayString = "${vintem.payments.retention.interval}")`; `public Result prune()`; `record Result(int idempotencyRecords, int outboxMessages)`.
- SQL: `DELETE FROM idempotency_record WHERE ctid IN (SELECT ctid FROM idempotency_record WHERE status = 'DONE' AND created_at < :cutoff LIMIT :batch)` looped until fewer than batch; same for `outbox_message WHERE published_at < :cutoff`.
- V10: `idempotency_record (created_at) WHERE status = 'DONE'`, `outbox_message (published_at) WHERE published_at IS NOT NULL`.

- [ ] Step 1: tests in `RetentionJobTest` (fail first):
  - `finishedKeyOlderThanRetentionIsDeletedAndARetryIsNew`: card payment with key K; advance clock 25h; `prune()` → `idempotencyRecords >= 1`; record for K gone; same request with K → 201 with a new payment id.
  - `finishedKeyYoungerThanRetentionIsKept`: advance 23h; prune; replay of K returns the same id.
  - `pendingKeyIsKeptAtAnyAge`: insert an `IN_PROGRESS` record via SQL with `created_at = now() - 30 days`; prune; still there.
  - `publishedOutboxRowsOlderThanRetentionAreDeletedUnpublishedKept`: insert two published rows (published_at now-25h relative to clock and now-1h) and one unpublished created now-30d via SQL; prune; only the 1h row and the unpublished row remain (match by message_id).
  - `deletesInBatches`: with batch size from properties (test property `vintem.payments.retention.batch-size=2`), 5 old published rows → all 5 deleted.
  - QueryPlanTest: both inner SELECTs use an index (no `Seq Scan`).
- [ ] Step 2: run `./gradlew :services:payments:test --tests '*RetentionJobTest' --tests '*QueryPlanTest'` → FAIL.
- [ ] Step 3: implement; bump `spring.task.scheduling.pool.size` to 3; register properties.
- [ ] Step 4: rerun → PASS. Commit.

### Task 2: Wallet throttle pruning

**Files:**
- Create: `services/wallet/src/main/resources/db/wallet/V4__sign_in_throttle_last_failed_at.sql`
- Modify: `SignInThrottleRepository.java` (`recordFailure(hash, max, lockUntil, Instant now)` sets `last_failed_at = :now`; new `int deleteIdle(Instant now, Instant failedBefore, int batch)`)
- Modify: `SessionService.java` caller.
- Create: `services/wallet/src/main/java/dev/vintem/wallet/session/SignInThrottleCleanup.java` (`@Scheduled(fixedDelayString = "${vintem.wallet.throttle-retention.interval}")`, `public int prune()`)
- Modify: `wallet.yml` → `vintem.wallet.throttle-retention: { idle: 24h, interval: 1h, batch-size: 1000 }` (properties record `ThrottleRetentionProperties`).
- Test: `services/wallet/src/test/java/dev/vintem/wallet/session/SignInThrottleCleanupTest.java`

- V4: `ADD COLUMN last_failed_at TIMESTAMPTZ`; backfill `now()` where `failed_sign_ins > 0 OR locked_until IS NOT NULL`.
- Idle = `(locked_until IS NULL OR locked_until <= :now) AND (last_failed_at IS NULL OR last_failed_at < :failedBefore)`.

- [ ] Step 1: tests (fail first):
  - `rowWithAnOldFailureAndNoLockIsDeleted`: one wrong password; advance 25h; prune → row gone.
  - `rowWithARecentFailureIsKept`: wrong password; advance 23h; prune → kept with `failed_sign_ins = 1`.
  - `lockedRowIsKeptWhileLocked`: lock via 5 wrong passwords, set `locked_until` to now+48h by SQL; advance 25h → kept; advance 25h more → deleted.
  - `rowFromASuccessfulSignInIsDeleted`: success only (row exists, no failure) → advance 1 min, prune → deleted (no failure, unlocked: nothing to keep). Then sign-in still works (row recreated).
  - `failureRecordsLastFailedAt`: after a wrong password, `last_failed_at` equals the clock time.
  - Existing `SignInThrottleConcurrencyTest` still green.
- [ ] Step 2–4: run `./gradlew :services:wallet:test --tests '*SignInThrottle*'` FAIL → implement → PASS. Commit.

### Task 3: Docs

- ADR `0017-retention.md` (both services, why not the starter cleanup, batching, key reuse after 24 h, throttle semantics); amend ADR 0015's retention bullet to point at 0017; ADR 0011 note on `last_failed_at`.
- README: retention settings (env-free, yml) in the config section; `docs/how-it-works.pt-BR.md` short paragraph.
- Full suite `./gradlew build` green. Commit.
