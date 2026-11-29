# P1 — Ledger Core Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A double-entry ledger service for the Pay showcase: accounts, balanced journal entries,
idempotent posting, consistent balances under concurrency, statements — runnable with `docker compose up`.

**Architecture:** Monorepo `heitorschleder/vintem` (Pay's product name: **Vintém**, recorded in
ADR 0001). First service: `services/ledger`, a Spring Boot app using `JdbcClient` with explicit SQL
(no JPA) so locking and invariants stay visible. Balances are materialized on `account` and updated
in the same transaction as the postings, with `SELECT … FOR UPDATE` on the involved accounts in
ascending id order (no deadlocks). Idempotency via a unique `idempotency_key` + request hash on the
journal entry.

**Tech Stack:** Java 21 toolchain, Spring Boot 3.5.16, Gradle 8.14.3 wrapper (Kotlin DSL),
Postgres 16, Flyway, Testcontainers (JUnit 5), Docker Compose, GitHub Actions.

**Spec:** `docs/superpowers/specs/2026-11-29-portfolio-roadmap-design.md` (Vitrine 1 — Pay) and the
backlog item P1 in `docs/superpowers/plans/2026-11-29-roadmap-backlog.md`.

## Global Constraints

- Java 21 LTS target (toolchain), Spring Boot 3.x, Gradle Kotlin DSL, Postgres 16.
- Money as integer minor units (`long amountMinor` + ISO 4217 `currency`), never floating point.
- Fresh clone → `docker compose up` + README steps work with no manual DB setup (Flyway, seed data).
- Public text in English; `docs/how-it-works.pt-BR.md` in Portuguese.
- No brand/name/logo of reference companies. README: "Built with AI under the direction and review of Heitor Schleder".
- Every commit ends with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.
- `CLAUDE.md` (DESIGN-RULES) binding: no dead code, no silenced errors, no premature abstractions.

## Review Focus

1. Same `Idempotency-Key` sent twice (retry) → exactly one journal entry; second call returns the original (200). Same key, different body → 409. (Task 3 tests)
2. Concurrent debits on one account (20 threads × 10 cents against a 100-cent balance) → exactly 10 succeed, balance 0, never negative. (Task 4 test)
3. Concurrent transfers A→B and B→A in parallel → no deadlock, totals conserved. (Task 4 test)
4. Unbalanced entry, single posting, zero/negative amount, currency mismatch with account, unknown account → 422 problem+json, nothing written. (Task 3 tests)
5. Sum of all debits equals sum of all credits across the whole ledger after any test run. (Task 4 invariant test)

---

## Domain decisions (apply to all tasks)

- `AccountType`: `ASSET`, `LIABILITY`, `EQUITY`, `REVENUE`, `EXPENSE`. Normal side: DEBIT for ASSET/EXPENSE, CREDIT otherwise.
- Balance is stored in the account's normal side: a posting on the normal side adds, the opposite side subtracts.
- `allowNegative` (default `false`): when false, a posting that would make the balance `< 0` fails with 422 `insufficient-balance` and the whole entry rolls back. System/clearing accounts set it `true`.
- Account `code` unique, pattern `^[a-z0-9][a-z0-9:._-]{2,99}$` (e.g. `customer:42:wallet`).
- Journal entry: ≥ 2 postings; each `amountMinor > 0`; posting currency == account currency; per currency Σdebit == Σcredit. Immutable once written (corrections are new entries).
- Postings get a `BIGSERIAL seq`, used as a stable cursor for statements.
- Errors: RFC 7807 `ProblemDetail`, `type` = `https://vintem.dev/problems/<slug>` (slugs: `validation`, `unbalanced-entry`, `currency-mismatch`, `account-not-found`, `insufficient-balance`, `idempotency-conflict`, `duplicate-account-code`).

## File Structure (`~/projects/portfolio/vintem`)

```
settings.gradle.kts, gradlew*, gradle/wrapper/          root build, includes services:ledger
services/ledger/build.gradle.kts
services/ledger/Dockerfile                               multi-stage, eclipse-temurin:21
services/ledger/src/main/java/dev/vintem/ledger/
  LedgerApplication.java
  account/  AccountType.java Account.java AccountRepository.java AccountService.java AccountController.java
  entry/    Direction.java PostingRequest.java JournalEntryRequest.java JournalEntry.java Posting.java
            EntryValidator.java JournalEntryRepository.java PostingService.java JournalEntryController.java
            StatementController.java
  error/    LedgerException.java ProblemHandler.java
services/ledger/src/main/resources/application.yml
services/ledger/src/main/resources/db/migration/V1__ledger_schema.sql
services/ledger/src/main/resources/db/seed/V1000__sample_accounts.sql
services/ledger/src/test/java/dev/vintem/ledger/...      unit + Testcontainers tests
compose.yaml                                             postgres:16 + ledger
.github/workflows/ci.yml                                 ./gradlew build
docs/adr/0001-product-name-and-repo-layout.md
docs/adr/0002-materialized-balances-and-row-locking.md
docs/adr/0003-idempotent-journal-entries.md
docs/how-it-works.pt-BR.md, README.md
```

### Task 1: Repo + build skeleton + schema

**Files:** create repo from template; root Gradle files; `services/ledger/build.gradle.kts`; `LedgerApplication.java`; `application.yml`; `V1__ledger_schema.sql`; test `LedgerApplicationTest.java` + `PostgresTestBase.java`.

**Interfaces:** Produces `abstract class PostgresTestBase` (static `@Container @ServiceConnection PostgreSQLContainer<?>("postgres:16-alpine")`, `@SpringBootTest(webEnvironment = RANDOM_PORT)`) used by all integration tests.

- [ ] Create repo: `cd ~/projects/portfolio && gh repo create heitorschleder/vintem --private --template heitorschleder/repo-template --clone`; branch `p1-ledger-core`.
- [ ] Generate wrapper with the cached Gradle 8.14.3 (`~/.gradle/wrapper/dists/gradle-8.14.3-all/*/gradle-8.14.3/bin/gradle wrapper --gradle-version 8.14.3`).
- [ ] Build: plugins `org.springframework.boot` 3.5.16, `io.spring.dependency-management` 1.1.7; deps `spring-boot-starter-web`, `-jdbc`, `-validation`, `-actuator`, `flyway-core`, `flyway-database-postgresql`, `postgresql`; test `spring-boot-starter-test`, `spring-boot-testcontainers`, `org.testcontainers:junit-jupiter`, `org.testcontainers:postgresql`. Toolchain 21.
- [ ] Schema `V1__ledger_schema.sql`:
  - `account(id UUID PK, code TEXT UNIQUE NOT NULL, name TEXT NOT NULL, type TEXT NOT NULL CHECK in 5 types, currency CHAR(3) NOT NULL, allow_negative BOOLEAN NOT NULL DEFAULT false, balance_minor BIGINT NOT NULL DEFAULT 0, version BIGINT NOT NULL DEFAULT 0, created_at TIMESTAMPTZ NOT NULL DEFAULT now(), CHECK (allow_negative OR balance_minor >= 0))`
  - `journal_entry(id UUID PK, idempotency_key TEXT UNIQUE NOT NULL, request_hash TEXT NOT NULL, description TEXT NOT NULL, created_at TIMESTAMPTZ NOT NULL DEFAULT now())`
  - `posting(seq BIGSERIAL PK, entry_id UUID NOT NULL FK, account_id UUID NOT NULL FK, direction TEXT CHECK in ('DEBIT','CREDIT'), amount_minor BIGINT NOT NULL CHECK (amount_minor > 0), currency CHAR(3) NOT NULL, balance_after_minor BIGINT NOT NULL)`; index `(account_id, seq DESC)`.
- [ ] Test `contextLoadsAndMigrates`: context starts, `select count(*) from account` = 0. Run `./gradlew test` → PASS. Commit.

### Task 2: Accounts

**Interfaces:** Produces `AccountService.create(CreateAccountRequest) -> Account`, `AccountService.get(UUID) -> Account`, `AccountRepository.lockAll(Collection<UUID>) -> Map<UUID, Account>` (SELECT … WHERE id = ANY(?) ORDER BY id FOR UPDATE), `AccountRepository.updateBalance(UUID, long newBalance)`. `record Account(UUID id, String code, String name, AccountType type, String currency, boolean allowNegative, long balanceMinor, Instant createdAt)`. `AccountType.normalSide() -> Direction`.

- [ ] Unit test `AccountTypeTest`: ASSET/EXPENSE → DEBIT; LIABILITY/EQUITY/REVENUE → CREDIT.
- [ ] Integration test `AccountApiTest`: `POST /accounts {"code":"customer:1:wallet","name":"Wallet","type":"LIABILITY","currency":"BRL"}` → 201, `Location`, body `balanceMinor` 0; `GET /accounts/{id}` → 200 same body; duplicate code → 409 `duplicate-account-code`; currency `"brl"` or `"XX"` → 422 `validation`; unknown id → 404 `account-not-found`.
- [ ] Implement + `ProblemHandler` (`@RestControllerAdvice`, maps `LedgerException(slug, HttpStatus, detail)` and `MethodArgumentNotValidException`). Currency validated as `^[A-Z]{3}$` and `java.util.Currency.getInstance`.
- [ ] Tests PASS. Commit.

### Task 3: Journal entries (validation + idempotency)

**Interfaces:** `record PostingRequest(UUID accountId, Direction direction, long amountMinor, String currency)`; `record JournalEntryRequest(String description, List<PostingRequest> postings)`; `EntryValidator.validate(JournalEntryRequest)` (pure: ≥2 postings, amounts > 0, balanced per currency); `PostingService.post(String idempotencyKey, JournalEntryRequest) -> PostResult(JournalEntry entry, boolean replayed)`; `JournalEntryRepository.findByIdempotencyKey`, `insert`, `findById`.

Algorithm for `post` (one `@Transactional`):
1. `validate(request)`; `hash = sha256(canonical form of request)`.
2. `INSERT INTO journal_entry … ON CONFLICT (idempotency_key) DO NOTHING`. A concurrent request with the
   same key blocks on the unique index until the first commits. 0 rows inserted → read the existing
   entry: same hash → return it with `replayed=true`; different → 409 `idempotency-conflict`.
3. `lockAll(account ids)`; missing → 422 `account-not-found`; currency ≠ account currency → 422 `currency-mismatch`.
4. Apply postings in request order to the locked balances (normal side +, opposite −); negative with
   `!allowNegative` → 422 `insufficient-balance` (exception rolls back the entry row too).
5. Insert postings with `balance_after_minor`, update balances.

- [ ] Unit tests `EntryValidatorTest`: single posting → `validation`; amount 0 and −1 → `validation`; 100 D vs 90 C → `unbalanced-entry`; BRL balanced + USD balanced in one entry → ok; BRL 100 D vs USD 100 C → `unbalanced-entry`.
- [ ] Integration `JournalEntryApiTest`: missing `Idempotency-Key` → 400; transfer 1000 from `cash` (ASSET, allowNegative) to `wallet` (LIABILITY) → 201, wallet balance 1000, cash balance 1000 (debit on asset increases); same key + same body → 200 same id, balances unchanged; same key + different body → 409; currency mismatch → 422 and no balance change; wallet overdraft → 422 `insufficient-balance`; `GET /journal-entries/{id}` returns postings.
- [ ] Implement. Tests PASS. Commit.

### Task 4: Concurrency, invariants, statement

**Interfaces:** `GET /accounts/{id}/postings?before={seq}&limit={1..100, default 50}` → `{"items":[{seq, entryId, direction, amountMinor, currency, balanceAfterMinor, createdAt, description}], "nextBefore": seq|null}` newest first.

- [ ] `ConcurrencyTest.parallelDebitsNeverOverdraw`: wallet funded with 100; 20 threads each move 10 wallet→merchant with distinct keys via `PostingService` → exactly 10 successes, 10 `insufficient-balance`, wallet 0, merchant 100.
- [ ] `ConcurrencyTest.crossTransfersDoNotDeadlock`: A and B funded 1000 each; 50 A→B and 50 B→A of 1 in parallel, all succeed within 30 s; A + B == 2000.
- [ ] `ConcurrencyTest.sameKeyInParallelPostsOnce`: 10 threads, same key and body → 1 entry row, balance moved once, all calls return the same entry id.
- [ ] `LedgerInvariantTest`: after the above, `sum(debits) == sum(credits)` per currency and each `account.balance_minor` equals the replay of its postings.
- [ ] `StatementApiTest`: 3 entries → `limit=2` returns newest 2 + `nextBefore`; following the cursor returns the oldest 1 and `nextBefore` null; `limit=0` → 422.
- [ ] Implement statement. Tests PASS. Commit.

### Task 5: Run it — compose, seed, CI, docs

- [ ] `Dockerfile` (build with wrapper in `eclipse-temurin:21-jdk`, run in `eclipse-temurin:21-jre`, non-root). `compose.yaml`: `postgres:16-alpine` with healthcheck; `ledger` on 8080 with `SPRING_FLYWAY_LOCATIONS=classpath:db/migration,classpath:db/seed`.
- [ ] Seed `V1000__sample_accounts.sql`: sample accounts `sandbox:cash` (ASSET, allowNegative), `sandbox:revenue:fees` (REVENUE), `sample:customer:ana:wallet` and `sample:customer:bruno:wallet` (LIABILITY) — all BRL, names labeled "Sample".
- [ ] Verify: `docker compose up -d --build`, post a funding entry with curl, `GET` balance, `docker compose down -v`.
- [ ] CI: `actions/setup-java@v4` temurin 21, `./gradlew build`.
- [ ] README (what, architecture, run, curl walkthrough, tests), ADRs 0001–0003, `docs/how-it-works.pt-BR.md`. Commit.
