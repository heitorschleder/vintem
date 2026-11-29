# P6 Digital Account App Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A Flutter app where a sample account holder signs in, sees the wallet balance and statement, sends Pix to another Vintém holder (by key or copy-and-paste code) and receives Pix (keys + QR code), backed by a new `wallet` service that moves money only through the ledger.

**Architecture:** New Spring Boot service `services/wallet` (own Postgres database `wallet`) owns account holders, sessions, Pix keys and Pix transfers. A transfer follows the payments pattern (ADR 0004): reserve a `PENDING` row under the caller's Idempotency-Key, post one journal entry to the ledger with key `wallet:transfer:<id>`, then mark it `COMPLETED`; a resumer finishes transfers the ledger never confirmed. BR Code encoding/decoding moves to a shared Gradle library `libs/pix` used by payments and wallet. The app (`apps/mobile`, Flutter 3.35.7 via fvm) talks only to wallet over HTTP with a bearer session token.

**Tech Stack:** Java 21, Spring Boot 3.5.16, Postgres 16, Flyway, Testcontainers, spring-security-crypto (BCrypt only); Flutter 3.35.7 / Dart 3.9, packages `http`, `intl`, `qr_flutter`, `uuid`; Playwright (e2e + screenshots against `flutter build web`).

**Spec:** `docs/superpowers/specs/2026-11-29-portfolio-roadmap-design.md` (Vitrine 1 — Pay: "app de conta digital (Flutter)"); backlog item P6 "balance, statement, Pix send/receive".

## Global Constraints

- Java 21 toolchain, Spring Boot 3.x, Gradle Kotlin DSL, Postgres 16, Flyway migrations, Testcontainers for integration tests.
- Mobile: Flutter 3.35 via fvm (`fvm flutter ...`; `apps/mobile/.fvmrc` pins `3.35.7`).
- Money is integer minor units (`long`/`int` cents + `BRL`), never floating point — also in Dart (amount input builds cents from digits).
- Everything runs locally; `docker compose up --build` brings wallet up with seeded sample holders; no manual DB setup, also on an existing Postgres volume.
- Public text (README, ADRs, code, commits, UI copy) in English; `docs/how-it-works.pt-BR.md` in Portuguese.
- `CLAUDE.md` (DESIGN-RULES) binding: reuse the P5 tokens (neutral greys, deep teal `#0d5c58` accent, 4 px radius, 4 px spacing scale), "Sandbox" label visible, sample data labelled, no decoration, no screen whose backend does not exist (no camera QR scan, no merchant-charge payment).
- Every commit ends with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.

## Decisions (fixed for the implementer)

- Service: `services/wallet`, package `dev.vintem.wallet`, config file `wallet.yml` (`WalletApplication.CONFIG_NAME = "spring.config.name=wallet"`, same reason as payments), host port `${WALLET_PORT:-8412}`.
- Sample holders (seed `db/wallet-seed`): Ana Lima → ledger `…0003`, Bruno Souza → ledger `…0004`. Sign-in with CPF digits + password `vintem-sandbox` (bcrypt hash literal in the seed). CPFs are fake but check-digit valid: Ana `52998224725`, Bruno `11144477735`. Keys: Ana `ana.lima@example.com` (EMAIL), `+5511987650001` (PHONE), `52998224725` (CPF), `3f1c2b4e-8a6d-4e0f-9b7a-2c5d8e1f4a60` (RANDOM); Bruno `bruno.souza@example.com`, `+5521987650002`, `11144477735`, `b7e4d2a1-5c3f-4a8e-9d6b-1e2f3a4b5c6d`.
- Sessions: opaque token `vw_` + 32 random bytes base64url, stored as SHA-256 hex, TTL `vintem.wallet.session-ttl: 12h`. 5 consecutive failed sign-ins lock the holder for 15 min (`429 too-many-attempts`, `Retry-After`). Unknown CPF and wrong password give the same `401 invalid-credentials`. App keeps the token in memory only (sign in again after restart; ADR records why).
- Transfer limit per Pix: `vintem.wallet.pix.max-transfer-minor: 500000` (R$ 5.000,00). Description optional, max 140 chars.
- Failed transfers (insufficient balance) release their Idempotency-Key, like ADR 0004: unique index on `(holder_id, idempotency_key) WHERE status <> 'FAILED'`.
- Problem types (`https://vintem.dev/problems/<slug>`): `unauthenticated` 401, `invalid-credentials` 401, `too-many-attempts` 429, `validation` 422/400, `pix-key-not-found` 404, `self-transfer` 422, `limit-exceeded` 422, `insufficient-balance` 422, `idempotency-conflict` 409, `invalid-pix-code` 422, `transfer-not-found` 404, `ledger-unavailable` 503 + `Retry-After: 2`.
- Statement lines: wallet is a LIABILITY account, so ledger `CREDIT` = money in, `DEBIT` = money out. Lines whose `entryId` matches a completed transfer get `kind` `PIX_SENT`/`PIX_RECEIVED` and the counterparty name; others are `OTHER` with the ledger description.
- ADR `0011-wallet-service-and-holder-sessions.md` (0010 is taken by the open P5 PR).

## Review Focus

- Double tap / retried "Send" with the same Idempotency-Key → one ledger entry, the replay returns the same transfer (`Idempotent-Replayed: true`); the app reuses the key on retry after a 503.
- Parallel transfers that together exceed the balance → balance never negative, completed transfers sum ≤ opening balance (ledger locks; tested with threads through the wallet API).
- Ledger down during a transfer → `503`, transfer stays `PENDING`, retry with the same key or the resumer completes it exactly once.
- Pasted code that is malformed, has a wrong CRC, or names a key no holder owns → `422 invalid-pix-code` / `404 pix-key-not-found`, never a transfer.
- Expired or signed-out token → `401`; the app drops the session and returns to sign-in with a message.

---

### Task 1: Shared `libs/pix` BR Code library

**Files:**
- Create: `libs/pix/build.gradle.kts` (`java-library`, Java 21 toolchain, JUnit 5 + AssertJ), `libs/pix/src/main/java/dev/vintem/pix/BrCode.java`, `libs/pix/src/test/java/dev/vintem/pix/BrCodeTest.java`
- Modify: `settings.gradle.kts` (`include("libs:pix")`), `services/payments/build.gradle.kts` (`implementation(project(":libs:pix"))`), `PaymentService` import; delete `services/payments/src/main/java/dev/vintem/payments/pix/BrCode.java` and move its test; `services/*/Dockerfile` (`COPY libs libs` before the build).

**Interfaces — Produces:**
- `BrCode.payload(String key, String name, String city, long amountMinor, String txid): String` (unchanged behaviour, dynamic charge).
- `BrCode.staticPayload(String key, String name, String city, Long amountMinorOrNull): String` — field 54 omitted when null, field 62 `05` = `***`.
- `BrCode.parse(String payload): BrCode.Parsed` where `record Parsed(String key, Long amountMinor, String name, String city, String txid)`; throws `IllegalArgumentException` on bad TLV structure, missing `br.gov.bcb.pix` GUI, missing key, or CRC mismatch. Amount `"12.30"` → `1230L` parsed with `BigDecimal`/string split, never `double`.

- [ ] Step 1: Move the existing `BrCodeTest` cases and add: `staticPayloadWithoutAmountHasNoField54`, `parseRoundTripsDynamicAndStatic` (key, amount, name, city, txid equal), `parseRejectsWrongCrc` (flip last char), `parseRejectsTruncatedField`, `parseRejectsNonPixGui`.
- [ ] Step 2: `./gradlew :libs:pix:test` → FAIL (class missing).
- [ ] Step 3: Implement; point payments at it.
- [ ] Step 4: `./gradlew build` → green; `docker compose build payments ledger` succeeds.
- [ ] Step 5: Commit `refactor: move BR Code to shared libs/pix with static codes and parsing`.

### Task 2: Wallet service, holders and sessions

**Files:**
- Create: `services/wallet/build.gradle.kts` (as payments minus Kafka, plus `org.springframework.security:spring-security-crypto`, `project(":libs:pix")`, test dep `project(":services:ledger")`), `services/wallet/Dockerfile`, `src/main/resources/wallet.yml`, `db/wallet/V1__wallet_schema.sql`, `db/wallet-seed/R__sample_holders.sql`, packages `dev.vintem.wallet.{holder,session,error,ledger}`.
- Test: `WalletTestBase` (Postgres container with `ledger` + `wallet` DBs, real ledger in-JVM with seed, like `PaymentsTestBase`), `WalletApi` helper, `session/SessionApiTest`, `holder/MeApiTest`.

**Schema (V1):** `holder(id uuid pk, name text, document char(11) unique, ledger_account_id uuid unique, password_hash text, failed_sign_ins int default 0, locked_until timestamptz, created_at)`, `session(id uuid pk, holder_id fk, token_hash text unique, expires_at, created_at)`, `pix_key(key text pk, type text check in (CPF,EMAIL,PHONE,RANDOM), holder_id fk, created_at)`, `pix_transfer(id uuid pk, holder_id fk, idempotency_key text, request_hash text, recipient_holder_id fk, recipient_key text, amount_minor bigint check > 0, description text, status text check in (PENDING,COMPLETED,FAILED), ledger_entry_id uuid unique, created_at, completed_at)` + partial unique index above + index `(status, created_at) WHERE status='PENDING'`.

**Interfaces — Produces:**
- `POST /sessions {document, password}` → `201 {token, expiresAt, holder:{id,name}}`.
- `DELETE /sessions/current` → `204`.
- `GET /me` → `{id, name, document, balanceMinor, currency, pixKeys:[{key,type}]}` (balance read from ledger `GET /accounts/{id}`; ledger down → 503).
- `SessionAuthFilter` (skips `POST /sessions`, `/actuator/`, `/error`), request attribute `CurrentHolder.ATTRIBUTE` holding `Holder`.
- `WalletException` + `ProblemHandler` with the slugs above; `LedgerClient.account(UUID): LedgerAccount(id, balanceMinor, currency)`, `LedgerClient.post(key, description, postings): UUID entryId`, `LedgerClient.statement(UUID, Long before, int limit)`.

- [ ] Step 1: Tests: `signInReturnsTokenThatAuthenticatesMe` (Ana balance 150000), `wrongPasswordAndUnknownDocumentLookTheSame`, `fifthFailureLocksForFifteenMinutes` (6th attempt with the right password → 429 + Retry-After; after clock +15 min → 201), `expiredTokenIsRejected` (clock + 12h + 1s → 401), `signOutRevokesToken`, `missingOrGarbageBearerIs401`.
- [ ] Step 2: `./gradlew :services:wallet:test` → FAIL.
- [ ] Step 3: Implement (injectable `Clock` like payments `MutableClock`).
- [ ] Step 4: Tests pass.
- [ ] Step 5: Commit `feat(wallet): holders, sessions and balance`.

### Task 3: Pix key lookup and transfers

**Files:** `dev.vintem.wallet.pix.{PixKeyController, PixTransferController, TransferService, TransferRepository, PixTransfer, CreateTransferRequest, PendingTransferResumer}`; tests `pix/PixKeyApiTest`, `pix/TransferApiTest`, `pix/TransferConcurrencyTest`, `pix/TransferLedgerOutageTest`.

**Interfaces — Produces:**
- `GET /pix/keys/{key}` → `{key, type, name, maskedDocument}` (`***.482.247-**` style: digits 4–9 visible); keys are matched exactly after trim, email lower-cased.
- `POST /pix/transfers` header `Idempotency-Key` (1–255 chars), body `{key, amountMinor, description?}` → `201 transfer` / `200` + `Idempotent-Replayed: true`. Transfer JSON: `{id, status, amountMinor, currency, description, recipient:{name, maskedDocument, key}, createdAt, completedAt}`.
- `GET /pix/transfers/{id}` → sender only, else 404 `transfer-not-found`.
- Ledger entry: description `"Pix transfer"`, postings DEBIT sender wallet / CREDIT recipient wallet, key `wallet:transfer:<id>`.
- `PendingTransferResumer.resume()` every 10 s for `PENDING` older than 10 s; off when `vintem.wallet.scheduling.enabled=false` (tests call it directly).

- [ ] Step 1: Tests: lookup found/not found/masking; transfer moves money Ana→Bruno (both balances); replay same key+body → same id, ledger moved once; same key different amount → 409; self-transfer → 422; amount 0 / 500001 → 422 validation / limit-exceeded; insufficient balance → 422 and the same key can be retried after a deposit; concurrency: 10 threads × R$ 200 from a holder with R$ 1.000 → exactly 5 COMPLETED, balance 0; outage: stop ledger (point base-url at a closed port via a second context or a `LedgerClient` test double toggled by property) → 503 PENDING, then retry same key → 201/200 COMPLETED, ledger entry count 1; resumer completes a PENDING transfer.
- [ ] Step 2: Run → FAIL. Step 3: Implement. Step 4: Pass.
- [ ] Step 5: Commit `feat(wallet): Pix transfers by key with idempotency and recovery`.

### Task 4: Statement and Pix codes

**Files:** `dev.vintem.wallet.statement.{StatementController, StatementLine}`, `dev.vintem.wallet.pix.PixCodeController`; tests `statement/StatementApiTest`, `pix/PixCodeApiTest`.

**Interfaces — Produces:**
- `GET /me/statement?before=&limit=` (limit 1–50, default 20) → `{items:[{seq, entryId, kind, title, counterpartyName, direction(IN|OUT), amountMinor, balanceAfterMinor, createdAt}], nextBefore}`. Titles: `Pix sent`, `Pix received`, else ledger description.
- `POST /pix/codes {key?, amountMinor?}` → `{copyPaste, key}`; key must be the holder's (default: the RANDOM key), name = holder name, city `SAO PAULO`.
- `POST /pix/codes/read {copyPaste}` → `{key, amountMinor, recipient:{name, maskedDocument}}`; bad code → 422 `invalid-pix-code`; unknown key → 404.

- [ ] Step 1: Tests: Ana sends Bruno R$ 10 → Ana's first line `PIX_SENT`, counterparty `Bruno Souza`, OUT 1000; Bruno's `PIX_RECEIVED` from `Ana Lima`; opening deposit is `OTHER` "Sample opening deposit"; paging with `nextBefore`; code create → read round trip with and without amount; key not owned → 422 validation; payments' charge code (key `7d9f0335-…`) → 404.
- [ ] Steps 2–4: fail, implement, pass. Step 5: Commit `feat(wallet): statement with counterparties and Pix codes`.

### Task 5: Compose, docs, ADR

**Files:** `compose.yaml` (service `wallet`, `postgres-init` one-shot that creates database `wallet` when missing, CORS env), `infra/postgres/init.sql`, `services/wallet` CORS config (`vintem.wallet.cors.allowed-origin-patterns`, default `http://localhost:*`), `infra/prometheus/prometheus.yml` (scrape wallet), `README.md`, `docs/adr/0011-...md`, `docs/how-it-works.pt-BR.md`.

- [ ] Step 1: Test `CorsTest`: preflight from `http://localhost:5555` allowed, from `http://evil.example` rejected.
- [ ] Step 2: `docker compose up --build -d` on the existing volume → wallet healthy; curl sign-in, `/me`, transfer, statement; `docker compose down`.
- [ ] Step 3: README "Digital account" section (curl walkthrough + app run steps), ADR, study guide section.
- [ ] Step 4: Commit `feat: wallet in compose, ADR 0011, docs`.

### Task 6: Flutter app foundation

**Files:** `apps/mobile` (`fvm flutter create --org dev.vintem --project-name vintem_wallet --platforms ios,android,web`), `.fvmrc`, `lib/theme.dart` (tokens), `lib/money.dart`, `lib/api/{wallet_api.dart, models.dart, problem.dart}`, `lib/session.dart`; tests `test/money_test.dart`, `test/wallet_api_test.dart`.

**Interfaces — Produces:**
- `formatBrl(int minor) → "R$ 1.500,00"`; `AmountInputFormatter` (TextInputFormatter: digits only, value = cents, max 9 digits); `parseAmount(String) → int`.
- `WalletApi(baseUrl, http.Client, tokenGetter)` with `signIn`, `signOut`, `me`, `statement({int? before})`, `lookupKey`, `transfer({key, amountMinor, description, idempotencyKey})`, `createCode({amountMinor})`, `readCode`; non-2xx → throws `ApiProblem(status, slug, detail, retryAfter)`; network error → `ApiProblem.offline`.
- `Session extends ChangeNotifier { token, holderName, signIn, signOut, expire(message) }`; any `ApiProblem` 401 on an authenticated call → `session.expire('Your session ended. Sign in again.')`.
- Base URL from `--dart-define=WALLET_URL=` (default `http://localhost:8412`; Android emulator users pass `http://10.0.2.2:8412`).

- [ ] Step 1: Tests: format 0, 5, 150000, 123456789; formatter "1"→"0,01", "12345"→"123,45"; API client against `MockClient`: bearer header, Idempotency-Key header, problem parsing, 401 → `ApiProblem.status==401`.
- [ ] Steps 2–4: `fvm flutter test` fail → implement → pass; `fvm flutter analyze` clean.
- [ ] Step 5: Commit `feat(mobile): app scaffold, theme tokens, money and API client`.

### Task 7: Screens — sign in, home (balance + statement)

**Files:** `lib/main.dart`, `lib/screens/{sign_in_screen.dart, home_screen.dart}`, `lib/widgets/{statement_list.dart, sandbox_label.dart, problem_banner.dart}`; tests `test/screens/sign_in_test.dart`, `test/screens/home_test.dart` (fake `WalletApi` via an abstract `WalletGateway` interface implemented by `WalletApi`).

- Sign in: CPF field (digits, 11), password, "Sign in" button disabled while busy, error text from problem (`invalid-credentials` → "CPF or password is incorrect.", `too-many-attempts` → "Too many attempts. Try again in N minutes."), sample-account hint ("Sandbox · sample accounts: Ana 529.982.247-25, Bruno 111.444.777-35, password vintem-sandbox").
- Home: app bar with name + "Sandbox" label + sign out; balance block; two actions "Send Pix", "Receive"; statement list (date-grouped rows: title, counterparty, signed amount with +/− and text, never colour only), loading / empty ("No movements yet. Pix you send or receive appears here.") / error with retry; "Load more" when `nextBefore`; pull to refresh. Max content width 560 on wide screens.

- [ ] Steps: widget tests for each state and each error message → fail → implement → pass → commit `feat(mobile): sign in and home with statement`.

### Task 8: Screens — send and receive

**Files:** `lib/screens/{send_screen.dart, confirm_transfer_screen.dart, receipt_screen.dart, receive_screen.dart}`; tests for each.

- Send: one field "Pix key or copy-and-paste code"; input starting with `000201` is read via `readCode`, otherwise `lookupKey`; errors inline. Confirm: recipient name + masked CPF + key, amount (prefilled and locked if the code had one), optional description, "Send R$ X" button. Idempotency key generated once per confirm screen (`Uuid().v4()`), reused for every retry; button disabled while in flight; 503 → message "The transfer is not confirmed yet. Try again; it will not be sent twice." with "Try again"; 422 insufficient → "Not enough balance."; success → receipt (amount, recipient, date/time, transfer id) with "Done" returning home and refreshing.
- Receive: list holder keys (type label + value + Copy), amount field (optional) + "Create code" → QR (`QrImageView`, 220 px) + copy-paste text + Copy.

- [ ] Steps: widget tests: code path prefills and locks amount; double tap sends one request; 503 then retry uses the same idempotency key; copy buttons write clipboard → fail → implement → pass → commit `feat(mobile): send and receive Pix`.

### Task 9: CI, e2e and screenshots

**Files:** `.github/workflows/ci.yml` (job `mobile`: `subosito/flutter-action@v2` with `flutter-version: 3.35.7`, `flutter pub get`, `flutter analyze`, `flutter test`), `apps/mobile/e2e/{package.json, playwright.config.ts, wallet.spec.ts, README.md}`, `apps/mobile/README.md`.

- e2e runs against `docker compose up` + `fvm flutter build web --dart-define=WALLET_URL=http://localhost:8412` served on port 5555: Ana signs in, sends R$ 12,34 to `bruno.souza@example.com`, balance drops by 1234, statement shows "Pix sent · Bruno Souza"; Bruno signs in and sees "Pix received". The app enables semantics on web (`SemanticsBinding.instance.ensureSemantics()`) so Playwright finds labelled fields.
- Screenshots of every screen at 390 px and 1440 px into `apps/mobile/e2e/screenshots/` (gitignored), inspected for §10.

- [ ] Steps: run e2e green, inspect screenshots, fix findings, commit `test(mobile): e2e against compose, CI job`.
