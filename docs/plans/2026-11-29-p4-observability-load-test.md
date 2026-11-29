# P4 — Observability and Load Test Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Make Vintém observable and measured: traces from a merchant's HTTP call through the
ledger, the outbox and Kafka to the webhook fan-out in Tempo; RED and domain metrics in Prometheus;
one provisioned Grafana dashboard; and a k6 load test whose results are published in the README.

**Architecture:** Both services use Spring Boot's Micrometer Observation API with the OpenTelemetry
tracing bridge, exporting spans over OTLP/HTTP straight to Tempo (no collector: one backend, nothing
to fan out or sample at the edge; ADR 0009). Prometheus scrapes `/actuator/prometheus`. The outbox
breaks the call stack, so the W3C `traceparent` of the request is stored on the outbox row and the
relay publishes each event inside a span whose parent is that stored context; Kafka producer and
listener observations carry it on to the webhook consumer. k6 runs as a one-shot compose service
under the `load` profile.

**Tech Stack:** Java 21, Spring Boot 3.5.16 (actuator, Micrometer Observation), micrometer-tracing-bridge-otel,
opentelemetry-exporter-otlp, micrometer-registry-prometheus, spring-kafka observation, Prometheus 3,
Tempo 2, Grafana 12, k6 1.x, Testcontainers, opentelemetry-sdk-testing (`InMemorySpanExporter`).

**Spec:** `docs/superpowers/specs/2026-11-29-portfolio-roadmap-design.md` (sinais de senioridade:
"observabilidade"; Infra: "OpenTelemetry + Grafana (tudo no compose)"; Pay: "Teste de carga
documentado (k6)"), backlog item P4. Builds on P3 (branch `p3-merchants-webhooks-antifraud`, PR #3
open; this branch starts from it).

## Global Constraints

- Java 21 toolchain, Spring Boot 3.x, Gradle Kotlin DSL, Postgres 16, Kafka KRaft single broker.
- Everything runs locally: `docker compose up` brings the whole showcase up. No cloud, no paid services.
- Fresh clone → `docker compose up` + README steps work with no manual setup (Grafana datasources and dashboard provisioned from files).
- Public text in English; `docs/how-it-works.pt-BR.md` in Portuguese.
- No brand/name/logo of reference companies.
- Every commit ends with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.
- `CLAUDE.md` binding: no dead code, no silenced errors, no premature abstractions; dashboards are data-dense, no decorative panels.
- Never fabricate numbers: README load-test results come from an actual run, with the machine and settings stated.
- Metric tags are bounded sets (method, status, reason, rule, result). Never a payment id, merchant id or URL as a tag.
- Card numbers and API keys never appear in spans, metrics or logs.

## Review Focus

1. Tempo (or the exporter) is down → payments keep working; spans are dropped by the batch processor, no request fails. (Task 1: the test context has no OTLP endpoint and the whole suite still passes; Task 5: compose walkthrough with `docker compose stop tempo`.)
2. A transaction that rolls back (ledger down, idempotency conflict) → no `vintem.payments` increment; a replayed idempotency key → no second increment. (Task 2 test)
3. Outbox rows written before this change have no `trace_parent` → relay still publishes them, as root spans. (Task 3 test)
4. Prometheus scraping every 15 s and the relay polling every 500 ms → no trace per scrape or per poll in Tempo. (Task 1 test for `/actuator/*`; Task 3 test for the scheduled relay)
5. Load-test retries with the same `Idempotency-Key` → the first `201` response replayed with `Idempotent-Replayed: true`, never a second payment. (Task 6: k6 check on the replay share of traffic)

---

## Decisions

**Metrics (payments)** — names in Micrometer form; Prometheus adds `_total` / `_seconds`:

| Name | Type | Tags | Recorded |
|---|---|---|---|
| `vintem.payments` | counter | `method` (`card`,`pix`), `status` (`authorized`,`declined`,`pending`), `reason` (decline reason or `none`) | after commit of a new payment |
| `vintem.risk.signals` | counter | `rule` (`high_amount`, `card_velocity`, `repeated_declines`, `blocked_card`) | after commit, one per fired signal |
| `vintem.outbox.pending` | gauge | — | `count(*)` of unpublished rows, read at scrape |
| `vintem.outbox.oldest.age` | gauge (seconds) | — | age of the oldest unpublished row, 0 when none |
| `vintem.outbox.published` | counter | `result` (`published`,`failed`) | per event in the relay |
| `vintem.webhooks.attempts` | timer | `result` (`success`,`http_error`,`network_error`) | per send in the dispatcher |
| `vintem.webhooks.backlog` | gauge | — | `PENDING` deliveries, read at scrape |

Plus what Spring Boot already gives: `http.server.requests` (with percentile histograms on, for
p95/p99 and exemplars), `http.client.requests` (ledger calls), Hikari, JVM, Kafka client metrics.
Ledger gets only the built-in ones.

**Tracing**
- `management.tracing.sampling.probability: ${TRACING_SAMPLING_PROBABILITY:1.0}` (sandbox: keep everything).
- `management.otlp.tracing.endpoint: ${OTLP_TRACES_ENDPOINT:}` — empty means no exporter (tests, plain `bootRun`). Compose sets `http://tempo:4318/v1/traces`.
- `spring.kafka.template.observation-enabled: true`, `spring.kafka.listener.observation-enabled: true`.
- An `ObservationPredicate` bean in each service drops: server requests whose path starts with `/actuator`, and observations named `tasks.scheduled.execution` (the 500 ms relay and 1 s dispatcher would flood Tempo). Domain spans replace them: `outbox.publish` per event, `webhook.send` per delivery.
- Outbox: new column `trace_parent TEXT NULL` (migration `V6__outbox_trace_parent.sql`). `append` stores the current W3C `traceparent` (null when no span is active). The relay opens `outbox.publish` with that parent (root span when null), and sends inside its scope so the Kafka producer span and `traceparent` header follow.
- Log lines already get `[service,traceId,spanId]` from Spring Boot's correlation pattern once tracing is on; no change needed.

**Compose** (all in the default profile except k6):
- `tempo` (`grafana/tempo:2.8.2`), OTLP HTTP on 4318 inside the network, local storage on a named volume, 24 h retention.
- `prometheus` (`prom/prometheus:v3.5.0`), scrape `payments:8080` and `ledger:8080` every 5 s, `--enable-feature=exemplar-storage`; host port `${PROMETHEUS_PORT:-9410}`.
- `grafana` (`grafana/grafana:12.1.1`), anonymous access with the `Admin` role and the login form off (sandbox only, documented in ADR 0009), datasources Prometheus (exemplars → Tempo) and Tempo (trace → metrics link), dashboard `Vintém payments`; host port `${GRAFANA_PORT:-3410}`.
- `k6` (`grafana/k6:1.2.0`), `profiles: [load]`, runs `load/payments.js` against `http://payments:8080`, writes `load/results/summary.json`.

**Load test** (`load/payments.js`): `constant-arrival-rate`, default 50 iterations/s for 2 min after a
30 s ramp (`RATE`, `DURATION` env overrides). Iteration mix: 60 % card authorize + capture, 25 % Pix
charge + sandbox pay, 10 % list payments, 5 % replay of a card authorize with the same idempotency
key (expects the first response again, `201` + `Idempotent-Replayed: true`, same payment id). Card numbers: random Luhn-valid 16 digits starting
with `4` (avoid `0005`/`0051` endings), amounts R$ 1,00–R$ 300,00 so `high_amount` never fires.
Thresholds: `http_req_failed < 1%`, `http_req_duration{p(95)} < 250ms`, replay check rate `== 100%`.

---

### Task 1: Tracing and metrics wiring in both services

**Files:**
- Modify: `services/payments/build.gradle.kts`, `services/ledger/build.gradle.kts`
- Modify: `services/payments/src/main/resources/payments.yml`, `services/ledger/src/main/resources/application.yml`
- Create: `services/payments/src/main/java/dev/vintem/payments/ObservabilityConfig.java`
- Create: `services/ledger/src/main/java/dev/vintem/ledger/ObservabilityConfig.java`
- Create: `services/payments/src/test/java/dev/vintem/payments/ObservabilityTestBase.java`
- Test: `services/payments/src/test/java/dev/vintem/payments/observability/TracingTest.java`

**Interfaces:**
- Produces: `ObservabilityTestBase extends PaymentsTestBase`, annotated `@AutoConfigureObservability`, with property `management.tracing.sampling.probability=1.0`, a `@TestConfiguration` bean `InMemorySpanExporter spans()`, and helpers `List<SpanData> spansOf(String traceId)`, `SpanData awaitSpan(Predicate<SpanData> match)` (polls up to 10 s; batch processor flushes asynchronously). Used by Tasks 2–4.

- [ ] **Step 1:** Dependencies (both services): `implementation("io.micrometer:micrometer-tracing-bridge-otel")`, `implementation("io.opentelemetry:opentelemetry-exporter-otlp")`, `runtimeOnly("io.micrometer:micrometer-registry-prometheus")`; payments tests: `testImplementation("io.opentelemetry:opentelemetry-sdk-testing")`.
- [ ] **Step 2: Write the failing tests** in `TracingTest`:
  - `aCaptureIsOneTraceFromTheRequestToTheLedger`: authorize + capture through `PaymentsApi`; `awaitSpan` the SERVER span with attribute `uri == "/payments/{id}/capture"`; assert the same trace holds a CLIENT span with `uri == "/journal-entries"` (ledger call).
  - `actuatorRequestsAreNotTraced`: GET `/actuator/health` and `/actuator/prometheus` (200); then make one traced request and await it; assert no span carries a `uri` starting with `/actuator`.
  - `prometheusEndpointIsExposed`: GET `/actuator/prometheus` → 200, body contains `http_server_requests_seconds_bucket`.
- [ ] **Step 3:** Run `./gradlew :services:payments:test --tests '*TracingTest'` → FAIL (no prometheus endpoint, no spans).
- [ ] **Step 4:** Config: expose `health,prometheus`; `management.metrics.distribution.percentiles-histogram.http.server.requests: true` and `...http.client.requests: true`; tracing properties and Kafka observation flags from Decisions; `management.metrics.tags.service: ${spring.application.name}`. `ObservabilityConfig` (each service) declares `ObservationPredicate skipNoise()` rejecting `ServerRequestObservationContext` whose request URI starts with `/actuator` and observations named `tasks.scheduled.execution`.
- [ ] **Step 5:** Run the test → PASS. Run full `./gradlew build` → green (proves no exporter needed in tests: Review Focus 1).
- [ ] **Step 6:** Commit `feat: OpenTelemetry tracing and Prometheus metrics in both services`.

### Task 2: Payment and risk metrics

**Files:**
- Create: `services/payments/src/main/java/dev/vintem/payments/payment/PaymentMetrics.java`
- Modify: `services/payments/src/main/java/dev/vintem/payments/payment/PaymentService.java` (`createCard`, `createPix`)
- Test: `services/payments/src/test/java/dev/vintem/payments/observability/PaymentMetricsTest.java`

**Interfaces:**
- Produces: `@Component PaymentMetrics(MeterRegistry)` with `void created(Payment payment)` — registers a `TransactionSynchronization` (`afterCommit`) when a transaction is active, increments `vintem.payments` and one `vintem.risk.signals` per signal. Tag values lower-case.

- [ ] **Step 1: Write the failing tests** (extends `ObservabilityTestBase`, reads counters from the injected `MeterRegistry`; record each counter's value before the action and assert the delta):
  - `countsAuthorizedDeclinedAndPendingPayments`: approved card → `card/authorized/none` +1; `4000000000070005` → `card/declined/do_not_honor` +1; Pix → `pix/pending/none` +1.
  - `aReplayedKeyIsCountedOnce`: same key and body twice → +1.
  - `countsFiredRiskRules`: card of R$ 5.000,00 → `vintem.risk.signals{rule=high_amount}` +1 and `card/authorized/none` +1.
  - `aRolledBackPaymentIsNotCounted`: reuse a key with a different body after a first payment (409 `idempotency-conflict`) → the counter moves only for the first.
  - `metricsAppearInPrometheusFormat`: body of `/actuator/prometheus` contains `vintem_payments_created_total{` with `method="card"`.
- [ ] **Step 2:** Run → FAIL.
- [ ] **Step 3:** Implement `PaymentMetrics`; call `metrics.created(payment)` right after `payments.insert(payment)` in both create methods. Signal rule names come from `RiskSignal`'s existing rule code.
- [ ] **Step 4:** Run → PASS.
- [ ] **Step 5:** Commit `feat(payments): payment and risk counters`.

### Task 3: Trace context through the outbox and Kafka; outbox metrics

**Files:**
- Create: `services/payments/src/main/resources/db/payments/V6__outbox_trace_parent.sql`
- Create: `services/payments/src/main/java/dev/vintem/payments/outbox/TraceParent.java`
- Create: `services/payments/src/main/java/dev/vintem/payments/outbox/OutboxMetrics.java`
- Modify: `OutboxRepository.java` (`append` stores `trace_parent`; `OutboxEvent` gains `String traceParent`; new `Backlog backlog()`), `OutboxRelay.java`
- Test: `services/payments/src/test/java/dev/vintem/payments/observability/OutboxTracingTest.java`

**Interfaces:**
- Produces: `@Component TraceParent(Tracer, Propagator)` with `String current()` (W3C header value or `null`) and `Span.Builder continuing(String traceParent)` (new root when `traceParent` is null; caller names, starts and ends it). `OutboxRepository.Backlog(long pending, Duration oldestAge)`, `OutboxRepository.backlog()`.
- Consumes: `ObservabilityTestBase` (Task 1).

- [ ] **Step 1: Write the failing tests** (property `vintem.payments.webhooks.listener.enabled=true`):
  - `theWebhookConsumerContinuesTheRequestTrace`: register an endpoint (`WebhookTestSupport.endpoint`) for a fresh merchant, authorize a payment; read SERVER span trace id T; `outbox_event.trace_parent` for that payment contains T; drain `relay.publishBatch()`; await spans in T named `outbox.publish`, kind PRODUCER and kind CONSUMER.
  - `eventsWithoutTraceParentArePublishedAsRootSpans`: insert an outbox row with `trace_parent` NULL via `OutboxRepository.append` outside any span (call it in a `TransactionTemplate` from the test thread); drain; await an `outbox.publish` span with no parent (`parentSpanContext` invalid).
  - `theScheduledRelayLeavesNoSpans`: no span named `tasks.scheduled.execution` exists after the above (the predicate from Task 1).
  - `outboxBacklogIsExposed`: after draining, `vintem.outbox.pending` gauge == 0 and `vintem.outbox.published{result=published}` > 0.
- [ ] **Step 2:** Run → FAIL.
- [ ] **Step 3:** Implement. Migration: `ALTER TABLE outbox_event ADD COLUMN trace_parent TEXT;`. Relay per event: `Span span = traceParent.childOf(event.traceParent(), "outbox.publish").tag("event.type", event.type()).start()`, `try (var ws = tracer.withSpan(span)) { send(event) } finally { span.end() }`; on failure `span.error(cause)`. `OutboxMetrics` registers the two gauges (via `backlog()`) and the counter.
- [ ] **Step 4:** Run → PASS; run `*Outbox*` and `*Webhook*` tests → still green.
- [ ] **Step 5:** Commit `feat(payments): carry trace context through the outbox and Kafka`.

### Task 4: Webhook send spans and metrics

**Files:**
- Modify: `services/payments/src/main/java/dev/vintem/payments/webhook/WebhookDispatcher.java`, `WebhookDeliveryRepository.java` (new `long pendingCount()`)
- Create: `services/payments/src/main/java/dev/vintem/payments/webhook/WebhookMetrics.java`
- Test: `services/payments/src/test/java/dev/vintem/payments/observability/WebhookMetricsTest.java`

**Interfaces:**
- Produces: `@Component WebhookMetrics(MeterRegistry, WebhookDeliveryRepository)` with `void attempt(WebhookSender.Result result)` (result tag: `success` when `succeeded()`, `http_error` when status non-null, else `network_error`; duration = `result.durationMs()`), registers gauge `vintem.webhooks.backlog`.

- [ ] **Step 1: Write the failing tests** using `TestReceiver` (existing): receiver answering 500 then 200 → `vintem.webhooks.attempts{result=http_error}` count +1 then `{result=success}` +1; endpoint `http://localhost:1/hooks` → `network_error` +1; a `webhook.send` span exists per attempt with tag `http.status_code` (or `error`), no URL query string and no secret in its tags.
- [ ] **Step 2:** Run → FAIL.
- [ ] **Step 3:** Implement: the dispatcher wraps each send in a plain `Tracer` span named `webhook.send` (a root span: scheduled observations are off) and calls `WebhookMetrics.attempt(result)` for the timer; an Observation would create a second timer. Span tags: `webhook.event_type`, `webhook.attempt`, `http.status_code`.
- [ ] **Step 4:** Run → PASS.
- [ ] **Step 5:** Commit `feat(payments): webhook send spans and metrics`.

### Task 5: Observability stack in compose, Grafana dashboard, ADR

**Files:**
- Modify: `compose.yaml`
- Create: `infra/tempo/tempo.yaml`, `infra/prometheus/prometheus.yml`, `infra/grafana/provisioning/datasources/datasources.yaml`, `infra/grafana/provisioning/dashboards/dashboards.yaml`, `infra/grafana/dashboards/vintem-payments.json`
- Create: `docs/adr/0009-observability.md`

- [ ] **Step 1:** Compose services per Decisions; payments and ledger get `OTLP_TRACES_ENDPOINT: http://tempo:4318/v1/traces`. Fixed datasource UIDs `prometheus` and `tempo`.
- [ ] **Step 2:** Dashboard `Vintém payments` (uid `vintem-payments`), rows and panels — every panel answers an operator question, no single-stat decoration:
  - *Traffic*: requests/s by route (payments), error ratio 5xx by route, latency p50/p95/p99 by route (exemplars on).
  - *Payments*: created/s by method+status, declines/s by reason, risk signals/s by rule.
  - *Async*: outbox pending + oldest age, outbox publish failures/s, webhook attempts/s by result, webhook p95 send time, webhook backlog.
  - *Dependencies*: ledger client p95 and error ratio, Hikari active/pending connections (both services), JVM heap used.
- [ ] **Step 3: Verify** `docker compose up --build -d`; all containers healthy; `curl -s localhost:9410/api/v1/targets` shows both targets `up`; run the README card walkthrough; `curl -s 'localhost:3410/api/search?query=Vint'` finds the dashboard; query Tempo through Grafana's datasource proxy (`/api/datasources/proxy/uid/tempo/api/search?tags=service.name%3Dpayments`) returns traces; open one trace and check it holds payments SERVER, ledger SERVER, `outbox.publish`, PRODUCER and CONSUMER spans. Screenshot the dashboard and a trace with Playwright at 1440 px and inspect them.
- [ ] **Step 4: Verify Review Focus 1:** `docker compose stop tempo`, create a payment → 201; `docker compose start tempo`.
- [ ] **Step 5:** ADR 0009: Micrometer Observation + OTel bridge vs. the OTel Java agent (chosen: explicit, testable in-process, no agent jar in images); no collector yet (when one would be added); outbox trace propagation; noise predicate; sampling 1.0 in the sandbox vs. tail sampling in production; Grafana anonymous admin is sandbox-only.
- [ ] **Step 6:** `docker compose down`. Commit `feat: Tempo, Prometheus and Grafana in compose with a payments dashboard`.

### Task 6: k6 load test and published results

**Files:**
- Create: `load/payments.js`, `load/results/.gitkeep` (summary JSON is git-ignored except the committed run file below)
- Create: `docs/load-test.md` (method, machine, settings, results table, what the dashboard showed, bottleneck notes)
- Modify: `compose.yaml` (k6 service), `.gitignore`, `README.md`, `docs/how-it-works.pt-BR.md`

- [ ] **Step 1:** Write `load/payments.js` per Decisions (setup reads the sample key from `API_KEY` env, default the seeded sandbox key). Checks per request: expected status; replay iteration checks `Idempotent-Replayed: true` and the same payment id.
- [ ] **Step 2: Verify** a short smoke run: `RATE=5 DURATION=20s docker compose --profile load run --rm k6` → all checks pass.
- [ ] **Step 3:** Full run with defaults, on a fresh `docker compose down -v && up`. Save summary to `load/results/2026-11-29-summary.json`. If thresholds fail, find the bottleneck with the dashboard/traces (systematic-debugging), fix it if it is a real defect, or lower the stated target and say why — never edit numbers.
- [ ] **Step 4:** After the run, check the money: sample merchant wallet balance in the ledger equals sum of captured card + paid Pix amounts in the payments DB (one `psql` query each); record the result in `docs/load-test.md`.
- [ ] **Step 5:** README: "Observability" section (URLs, what is traced, the dashboard, how to find a trace from a log line or an exemplar), "Load test" section (command + results table: throughput, p50/p95/p99, error rate, machine). Study guide: Portuguese section on traces, metrics, the outbox trace hop and how to read the load test.
- [ ] **Step 6:** `./gradlew build` green; `docker compose down`. Commit `feat: k6 load test with published results`.
