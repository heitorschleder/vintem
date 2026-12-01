# P8 — Payments serves its OpenAPI document Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** `vintem` payments serves an OpenAPI 3 document generated from its controllers (springdoc), and the build fails when that document drifts from a committed copy.

**Architecture:** springdoc-openapi (API only, no Swagger UI) generates `/v3/api-docs` from the controllers. A small `OpenApiConfig` fixes everything that would otherwise vary or be wrong (server URL, security schemes, problem responses, the endpoints that return pre-serialized JSON as `String`). An integration test on the existing `PaymentsTestBase` compares the served document with `docs/openapi/payments.json`; a Gradle task rewrites the file. CI already runs `./gradlew build`, so drift fails CI.

**Tech Stack:** Spring Boot 3.5.16, springdoc-openapi-starter-webmvc-api 2.8.17 (the 3.x line targets Boot 4), JUnit 5, Testcontainers (existing base).

**Spec:** `docs/superpowers/specs/2026-11-29-portfolio-roadmap-design.md`; backlog item P8 in `docs/superpowers/plans/2026-11-29-roadmap-backlog.md`: "serve an OpenAPI document from payments (springdoc), checked in CI against a committed copy so drift fails the build." Consumers: S2b (vintem-sdk checks against it), A7 (prosa corpus).

## Global Constraints

- Java 21 toolchain, Spring Boot 3.x, Gradle Kotlin DSL.
- Public text (README, ADR, code, commits) in English; `docs/how-it-works.pt-BR.md` in Portuguese.
- Ports bound to `127.0.0.1` (ADR 0012); payments is `8411` on the host.
- Every commit ends with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.
- No new runtime surface beyond the document: no Swagger UI (YAGNI; the SDK repo already renders the spec with Redocly).

## Review Focus

1. Unauthenticated `GET /v3/api-docs` → 200 (the API key filter must let it through), while every merchant path is still 401 without a key.
2. Internal request attributes (`@RequestAttribute Merchant`, key hash) must not leak as parameters into the document.
3. Endpoints returning `ResponseEntity<String>` (card, pix, capture, void, refunds) must document `PaymentResponse`, not `string`.
4. Document is deterministic: no random test port in `servers`, keys sorted, so the drift test is not flaky.
5. A drift failure tells the developer the exact command to refresh the copy and where the documents differ.

---

### Task 1: Serve the document

**Files:**
- Modify: `services/payments/build.gradle.kts` (add `implementation("org.springdoc:springdoc-openapi-starter-webmvc-api:2.8.17")`)
- Modify: `services/payments/src/main/java/dev/vintem/payments/merchant/ApiKeyAuthFilter.java` (`shouldNotFilter`: also `/v3/api-docs` and `/v3/api-docs/**`, update Javadoc)
- Modify: `services/payments/src/main/resources/payments.yml` (`springdoc.writer-with-order-by-keys: true`, `springdoc.writer-with-default-pretty-printer: true`)
- Create: `services/payments/src/main/java/dev/vintem/payments/OpenApiConfig.java`
- Test: `services/payments/src/test/java/dev/vintem/payments/OpenApiDocumentTest.java`

**Interfaces:**
- Produces: `GET /v3/api-docs` (JSON). `OpenApiConfig` bean `OpenAPI paymentsOpenApi()` with info title `Vintém Payments API`, server `http://localhost:8411` (description "Local compose stack"), security schemes `apiKey` (HTTP bearer) applied globally and `adminToken` (header `X-Admin-Token`).

- [ ] **Step 1: Write the failing test** `OpenApiDocumentTest extends PaymentsTestBase`, using `TestRestTemplate` with no Authorization header:
  - `servesTheDocumentWithoutAnApiKey`: status 200, `openapi` starts with `3.`, `info.title == "Vintém Payments API"`, `servers[0].url == "http://localhost:8411"`.
  - `merchantPathsStillNeedAKey`: `GET /payments` without key → 401 (guards the filter change).
  - `listsEveryMerchantPath`: `paths` contains `/payments`, `/payments/card`, `/payments/pix`, `/payments/{id}`, `/payments/{id}/capture`, `/payments/{id}/void`, `/payments/{id}/refunds`, `/payments/{id}/operations`, `/payments/summary`, `/merchant`, `/api-keys`, `/api-keys/{id}`, `/webhook-endpoints`, `/webhook-endpoints/{id}`, `/webhook-deliveries`, `/webhook-deliveries/{id}`, `/webhook-deliveries/{id}/retry`, `/risk/blocked-cards`, `/risk/blocked-cards/{id}`, `/sandbox/pix/{txid}/pay`, `/admin/merchants`; and no `/actuator` or `/error` path.
  - `hidesRequestAttributes`: no operation has a parameter named `merchant`, `vintem.merchant` or any `CurrentMerchant` attribute name.
  - `declaresBearerApiKey`: `components.securitySchemes.apiKey.scheme == "bearer"`, top-level `security[0]` has `apiKey`.
- [ ] **Step 2: Run** `./gradlew :services:payments:test --tests '*OpenApiDocumentTest'` → FAIL (404/401 on `/v3/api-docs`).
- [ ] **Step 3: Implement** dependency, filter bypass, `OpenApiConfig`, yml settings.
- [ ] **Step 4: Run** the same command → PASS; also `--tests '*AuthenticationTest'` → PASS.
- [ ] **Step 5: Commit** `feat(payments): serve the OpenAPI document at /v3/api-docs`.

### Task 2: Make the document accurate

**Files:**
- Modify: `OpenApiConfig.java` (add an `OpenApiCustomizer`)
- Modify: `payment/PaymentController.java`, `merchant/AdminController.java`, `pix/SandboxPixController.java`, and the other controllers only where a test below needs it (`@Tag`, `@Operation(summary)`, `@ApiResponse`)
- Test: `OpenApiDocumentTest.java`

**Interfaces:**
- Consumes: Task 1 bean.
- Produces: components schemas `PaymentResponse` and `Problem`; every operation has a `default` response `application/problem+json` → `#/components/schemas/Problem`.

- [ ] **Step 1: Write failing tests** in `OpenApiDocumentTest`:
  - `paymentCreationDocumentsThePaymentBody`: for `post` on `/payments/card`, `/payments/pix`: responses `201` and `200` (replay) have `application/json` schema `$ref` ending `/PaymentResponse`; for `/payments/{id}/capture`, `/void`, `/refunds`: response `200` likewise. No such response has `type: string`.
  - `idempotencyKeyIsARequiredHeader`: those five operations have a `header` parameter `Idempotency-Key` with `required: true`.
  - `errorsAreProblemDocuments`: every operation has `responses.default.content["application/problem+json"].schema.$ref` ending `/Problem`; `components.schemas.Problem.properties` has `type`, `title`, `status`, `detail`.
  - `operatorAndSandboxPathsDoNotUseTheApiKey`: `/admin/merchants` post `security == [{adminToken: []}]`; `/sandbox/pix/{txid}/pay` post `security == []`.
- [ ] **Step 2: Run** `--tests '*OpenApiDocumentTest'` → the four new tests FAIL.
- [ ] **Step 3: Implement.** `@ApiResponse(responseCode = "201", content = @Content(mediaType = "application/json", schema = @Schema(implementation = PaymentResponse.class)))` (+ `200` "Replay of the first response for this Idempotency-Key", header `Idempotent-Replayed`) on create endpoints; `200` on capture/void/refund. Customizer: register `Problem` schema (`type` uri, `title`, `status` int, `detail`, `instance` uri), add `default` problem response to every operation, override security on `/admin/**` and `/sandbox/**`. One `@Tag` per controller (Payments, Merchant, API keys, Webhooks, Risk, Sandbox, Operator).
- [ ] **Step 4: Run** → PASS.
- [ ] **Step 5: Commit** `feat(payments): document payment bodies, problems and security per path`.

### Task 3: Committed copy and drift check

**Files:**
- Create: `docs/openapi/payments.json` (generated, never hand-edited)
- Create: `services/payments/src/test/java/dev/vintem/payments/OpenApiSnapshot.java` (pure, unit-testable)
- Create: `services/payments/src/test/java/dev/vintem/payments/OpenApiSnapshotTest.java`
- Create: `services/payments/src/test/java/dev/vintem/payments/OpenApiDriftTest.java`
- Modify: `services/payments/build.gradle.kts` (task `updateOpenApi`)

**Interfaces:**
- Produces: `static List<String> OpenApiSnapshot.differences(JsonNode committed, JsonNode served)` → JSON Pointers where they differ (added, removed or changed), sorted, empty when equal (object key order ignored, array order significant). `OpenApiDriftTest` reads system property `vintem.openapi.update`: `true` → writes the served document (pretty, trailing newline) to `<repo>/docs/openapi/payments.json`; otherwise asserts `differences` is empty, failing with `"docs/openapi/payments.json is out of date (" + n + " differences: " + first 10 pointers + "). Run ./gradlew :services:payments:updateOpenApi and commit the file."`. Gradle `updateOpenApi` (type `Test`, group `documentation`) runs only `*OpenApiDriftTest` with that property `true`, `outputs.upToDateWhen { false }`.

- [ ] **Step 1: Write failing unit tests** `OpenApiSnapshotTest`: equal docs with different key order → `[]`; changed value at `/info/version` → `["/info/version"]`; added path `/paths/~1x` → `["/paths/~1x"]`; removed array element → pointer of that index.
- [ ] **Step 2: Run** `--tests '*OpenApiSnapshotTest'` → FAIL (class missing).
- [ ] **Step 3: Implement `OpenApiSnapshot.differences`** (recursive walk, pointer escaping `~0`/`~1`).
- [ ] **Step 4: Run** → PASS.
- [ ] **Step 5: Write `OpenApiDriftTest`**, run `--tests '*OpenApiDriftTest'` → FAIL (file missing → message names the update command).
- [ ] **Step 6: Add `updateOpenApi`**, run `./gradlew :services:payments:updateOpenApi` → writes `docs/openapi/payments.json`; run the drift test again → PASS. Edit one description in the file by hand → FAIL with the pointer; restore.
- [ ] **Step 7: Commit** `test(payments): committed OpenAPI copy, build fails on drift`.

### Task 4: Docs

**Files:**
- Create: `docs/adr/0016-openapi-from-code.md` (0015 is taken by the open S1c PR): generated from code, committed copy as the contract other repos read, drift test in `./gradlew build` instead of a separate CI step, API-only (no Swagger UI), why `servers` is fixed.
- Modify: `README.md` (API section: `curl 127.0.0.1:8411/v3/api-docs`, the committed file, `updateOpenApi`), `docs/how-it-works.pt-BR.md` (short section), `.github/workflows/ci.yml` comment on the build step noting the drift check.

- [ ] **Step 1:** Write the ADR, README and guide changes.
- [ ] **Step 2:** `./gradlew build` → green. `docker compose up -d --build payments` (or the full stack), `curl -s 127.0.0.1:8411/v3/api-docs | jq .info.title` → `"Vintém Payments API"`; restore the stack's previous state.
- [ ] **Step 3: Commit** `docs: ADR 0016, README and study guide for the OpenAPI document`.
