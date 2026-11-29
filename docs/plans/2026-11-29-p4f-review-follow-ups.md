# P4F — vintem#4 Review Follow-ups Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Make the two ledger latency panels distinguishable, and keep the observability UIs (Grafana with anonymous Admin, Prometheus) off the LAN by binding them to loopback.

**Architecture:** Config and docs only: `infra/grafana/dashboards/vintem-payments.json`, `compose.yaml`, ADR 0009, README, `docs/load-test.md`, `docs/how-it-works.pt-BR.md`. No Java changes.

**Tech Stack:** Docker Compose, Grafana 12 provisioned dashboards, Prometheus 3.

**Spec:** backlog item P4F in `docs/superpowers/plans/2026-11-29-roadmap-backlog.md` (owner-written, two numbered items).

## Global Constraints

- Every commit ends with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.
- Public text in English; `docs/how-it-works.pt-BR.md` in Portuguese. `docs/DESIGN-RULES.md` §10 self-review before PR.
- Port variables stay overridable: `GRAFANA_PORT` (default 3410), `PROMETHEUS_PORT` (default 9410).

## Review Focus

- Tempo has no published port (services reach it as `tempo:4318` inside the compose network) → nothing to bind; ADR says so.
- Container-to-container traffic (Grafana → Prometheus/Tempo, services → Tempo, Prometheus → services) must keep working after loopback binding → verify Grafana datasources answer through the Grafana proxy API.
- `localhost` on macOS may resolve to `::1` first → README URLs keep working (Docker Desktop forwards both); verify `curl http://localhost:3410` too.
- ledger/payments ports stay on all interfaces (the P6 app on a physical phone needs LAN access to the API) → out of scope; raise as an owner question.
- Dashboard JSON must still be valid and provisioned → verify via Grafana search API that the dashboard loads and panel 7 has the new title.

---

### Task 1: Panel names and docs

**Files:**
- Modify: `infra/grafana/dashboards/vintem-payments.json` (panel id 7, panel id 22)
- Modify: `README.md` (Observability section), `docs/load-test.md` ("Reading the dashboard"), `docs/how-it-works.pt-BR.md` (observability bullet)

- [ ] **Step 1:** Panel 7 title → `Ledger calls from payments, p95`; description → client-side round trip (network, connection pool, ledger time), compare with panel 22. Panel 22 title → `Ledger server time by route, p95`; description → the ledger's own timer, excludes network and payments' pool wait.
- [ ] **Step 2:** Verify: `python3 -m json.tool infra/grafana/dashboards/vintem-payments.json >/dev/null` exits 0.
- [ ] **Step 3:** Docs: one short paragraph in README and a bullet in load-test.md explaining the gap between the two panels (time outside the ledger: network, payments' HTTP connection pool). Matching sentence in pt-BR guide.
- [ ] **Step 4:** Commit `docs(observability): tell client and server ledger latency panels apart`.

### Task 2: Loopback-only observability ports

**Files:**
- Modify: `compose.yaml` (prometheus, grafana `ports`)
- Modify: `docs/adr/0009-observability.md`, `README.md`

- [ ] **Step 1:** Before: `docker compose config --format json | jq '.services.grafana.ports, .services.prometheus.ports'` shows no `host_ip`.
- [ ] **Step 2:** Change to `"127.0.0.1:${PROMETHEUS_PORT:-9410}:9090"` and `"127.0.0.1:${GRAFANA_PORT:-3410}:3000"`; comment on why (anonymous Admin).
- [ ] **Step 3:** Verify config shows `"host_ip": "127.0.0.1"` for both.
- [ ] **Step 4:** ADR 0009 Grafana bullet: ports published on loopback only; Tempo/OTLP not published at all; reaching Grafana from another machine needs real auth first. README: note loopback binding under the URL table.
- [ ] **Step 5:** Runtime check with an isolated project name and free ports: `docker compose -p vintem-p4f up -d --build`; `docker compose -p vintem-p4f ps` shows `127.0.0.1:` for grafana and prometheus; `curl -fsS 127.0.0.1:<grafana>/api/health`, `curl -fsS 127.0.0.1:<prom>/-/ready`; Grafana datasource proxy query to Prometheus returns `up` series; LAN IP curl to the Grafana port fails; dashboard search returns `vintem-payments` with the new panel title. Then `docker compose -p vintem-p4f down -v`.
- [ ] **Step 6:** Commit `fix(compose): publish Grafana and Prometheus on loopback only`.
