# P10 — Per-address sign-in throttle in the wallet (comporta) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Limit `POST /sessions` per client IP in the wallet, so password spraying across many CPFs from one address is cut off, using `comporta` vendored as source with Redis in compose.

**Architecture:** `comporta-core` (no Spring) is copied into `libs/comporta` the way S1c vendored the outbox starter. The wallet builds one `RedisRateLimiter` (fail-fast Lettuce client, 200 ms) and an `AddressThrottle` component; `SessionController` passes `request.getRemoteAddr()` to `SessionService.signIn`, which takes one permit from a sliding window per address **before** any database or BCrypt work. Over budget → 429 problem with the existing slug `too-many-attempts` and `Retry-After`, so the Flutter app already shows the right message. Redis down → fail open (logged, counted): the per-CPF lockout in Postgres still bounds guessing per account, and sign-in must not depend on Redis.

**Tech Stack:** Java 21, Spring Boot 3.5.16, Lettuce (via Boot BOM), Redis 7, Testcontainers.

**Spec:** `docs/superpowers/specs/2026-11-29-portfolio-roadmap-design.md`; backlog item P10 in `docs/superpowers/plans/2026-11-29-roadmap-backlog.md`.

## Global Constraints

- Java 21 toolchain, Spring Boot 3.x, Gradle Kotlin DSL, Redis 7.
- Everything local: `docker compose up` works on a fresh clone; ports bound to `127.0.0.1` (ADR 0012); Redis unpublished.
- No publishing: comporta is vendored as source (`libs/comporta`, `VENDORED.md`), not pulled from a registry.
- Public text in English; `docs/how-it-works.pt-BR.md` in Portuguese.
- Every commit ends with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.
- Branch `p10-address-throttle` from `p9-retention` (P9 = vintem#18, still open).

## Decisions

- **Count every attempt, not only failures.** comporta has no zero-permit peek, and counting only failures means checking the password first, so a sprayer over the limit would still learn about a correct guess. Taking the permit first is atomic across replicas. Cost: a legitimate holder's successful sign-ins count too; the default (20 attempts per 15 min per address) leaves room for that.
- **Programmatic, not the starter's filter.** The filter answers `about:blank` problems; the wallet's clients read `https://vintem.dev/problems/too-many-attempts`. Only `comporta-core` is vendored.
- **Address = `getRemoteAddr()`.** No `X-Forwarded-For` parsing (any client can send it). Behind a proxy, `server.forward-headers-strategy` is the documented switch.
- **Fail open.** Degraded decisions allow and increment a counter tagged `outcome=degraded`.

## Review Focus

- Many parallel sign-ins from one address → at most `max-attempts` reach the credential check (Task 2 concurrency test).
- Redis unreachable at startup or mid-run → sign-in still works within ~200 ms extra, no 500 (Task 2 test with a stopped container).
- An address over its limit with the **right** password → still 429, never 201 (Task 2 test).
- Other addresses are unaffected by one address's exhaustion (Task 2 unit test on `AddressThrottle` keys).
- The existing suite signs in many times from 127.0.0.1 → base test config raises the limit so test order never matters (Task 2).

---

### Task 1: Vendor comporta-core

**Files:**
- Create: `libs/comporta/build.gradle.kts`, `libs/comporta/VENDORED.md`, `libs/comporta/LICENSE`, `libs/comporta/src/main/**` (copy of `comporta` `core/src/main` at `origin/main` 773184c)
- Modify: `settings.gradle.kts` (`include("libs:comporta")`)

- [ ] **Step 1:** Copy `core/src/main` from the comporta checkout at `origin/main`; build file: `java-library`, Boot 3.5.16 BOM, `api("io.lettuce:lettuce-core")`, `implementation("org.slf4j:slf4j-api")`. VENDORED.md states source, commit, "no local changes", update command, and that comporta's tests stay upstream.
- [ ] **Step 2:** `./gradlew :libs:comporta:compileJava` → BUILD SUCCESSFUL.
- [ ] **Step 3:** Commit `build: vendor comporta-core as libs/comporta`.

### Task 2: AddressThrottle in the wallet

**Files:**
- Create: `services/wallet/src/main/java/dev/vintem/wallet/session/AddressThrottle.java`, `AddressThrottleProperties.java`, `RateLimiterConfig.java` (same package)
- Modify: `SessionService.java` (`signIn(String document, String password, String clientAddress)`), `SessionController.java` (pass `HttpServletRequest.getRemoteAddr()`), `WalletException.java` (`tooManyAttemptsFromAddress(Duration)`), `services/wallet/build.gradle.kts`, `wallet.yml`, `WalletTestBase.java` (Redis Testcontainer, `vintem.wallet.address-throttle.max-attempts=10000`)
- Test: `services/wallet/src/test/java/dev/vintem/wallet/session/AddressThrottleApiTest.java`

**Interfaces:**
- `AddressThrottleProperties(int maxAttempts, Duration window, String redisUrl, Duration redisTimeout)` bound to `vintem.wallet.address-throttle` (defaults in `wallet.yml`: 20, 15m, `${WALLET_REDIS_URL:redis://localhost:6379}`, 200ms).
- `AddressThrottle.check(String clientAddress)`: takes one permit from `SlidingWindow.of("sign-in-address", maxAttempts, window)` keyed `ip:<address>`; throws `WalletException.tooManyAttemptsFromAddress(retryAfter)` when denied; increments `wallet.sign_in.address_throttle{outcome=allowed|denied|degraded}`.
- `RateLimiterConfig`: `RedisClient` bean (`FailFastRedisClient.create`, `destroyMethod = "shutdown"`), `RedisRateLimiter` bean with prefix `vintem-wallet`, `FailurePolicy.ALLOW`.
- `WalletException.tooManyAttemptsFromAddress(Duration wait)`: slug `too-many-attempts`, 429, Retry-After seconds, detail `too many sign-in attempts from this address; try again in N minutes`.

- [ ] **Step 1: Failing tests** in `AddressThrottleApiTest` (context with `max-attempts=3`, `window=15m`; `@BeforeEach` flushes Redis):
  - `fourthAttemptFromOneAddressIsRefusedAcrossDocuments`: 3 wrong-password sign-ins on 3 different fresh CPFs → 401 each; 4th on a 4th CPF → 429, type `problem("too-many-attempts")`, `Retry-After` between 1 and 900.
  - `rightPasswordIsRefusedOnceTheAddressIsOverItsLimit`: 3 failures, then Ana with the right password → 429, no session row inserted.
  - `parallelAttemptsFromOneAddressPassTheLimitAtMostMaxTimes`: 20 threads sign in with wrong passwords on fresh CPFs → exactly 3 × 401, 17 × 429.
  - `redisDownLetsSignInThrough`: stop the Redis container's network (`docker pause` via `getDockerClient().pauseContainerCmd`) → Ana signs in (201) within 2 s; unpause after.
  - Run `./gradlew :services:wallet:test --tests '*AddressThrottleApiTest'` → FAIL (no limit: 401 instead of 429).
- [ ] **Step 2:** Implement the interfaces above; call `addressThrottle.check(clientAddress)` first in `SessionService.signIn`, before the transaction.
- [ ] **Step 3:** `./gradlew :services:wallet:test` → all green (existing suite included).
- [ ] **Step 4:** Commit `feat(wallet): per-address sign-in throttle with comporta`.

### Task 3: Compose, docs

**Files:** `compose.yaml` (service `redis: redis:7-alpine`, healthcheck `redis-cli ping`, no ports; wallet `WALLET_REDIS_URL: redis://redis:6379`, `depends_on: redis: service_healthy`), `docs/adr/0018-per-address-sign-in-throttle.md`, `docs/adr/0011-...` (link forward), `README.md` (sign-in limits, Redis in the stack), `docs/how-it-works.pt-BR.md` (one section).

- [ ] **Step 1:** Edit compose; `docker compose config -q` passes.
- [ ] **Step 2:** If memory allows (owner's stacks), `docker compose up -d --build redis wallet` then 21 bad `curl` sign-ins → last one 429; `docker compose stop redis` → sign-in still 201/401. Otherwise record why it was skipped.
- [ ] **Step 3:** ADR + README + study guide. Commit `docs: ADR 0018 per-address sign-in throttle`.
