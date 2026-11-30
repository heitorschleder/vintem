# X2a — Vintém demo GIFs and architecture diagrams Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Vintém's README opens with two recorded demos (merchant dashboard, wallet app) and
Mermaid diagrams of the system and the card payment flow. A single command per app records the
demos again.

**Architecture:** Each demo is a Playwright spec with a separate config (`*.demo.config.ts`). It
records video of the real UI against the running compose stack and creates its own sample data
through the public APIs. A repo-root script (`scripts/demo-gif.sh`) turns the `.webm` into an
optimized GIF with ffmpeg, using a two-pass palette. GIFs live in `docs/images/` and the README
embeds them. Diagrams are Mermaid blocks in the README, which GitHub renders, and they replace
the ASCII sketch.

**Tech Stack:** Playwright 1.65 (already in `apps/dashboard` and `apps/mobile/e2e`), ffmpeg, Mermaid.

**Spec:** `docs/superpowers/specs/2026-11-29-portfolio-roadmap-design.md` (§2 "README em inglês com
vídeo/GIF de demo", "arquitetura documentada (ADRs, diagramas)"; §3 "a demo é vídeo/GIF gravado +
instruções no README").

## Global Constraints

- Everything runs locally; demos record against `docker compose up` (no hosted services).
- Public text in English; the sample merchant is labeled "(sample)" (DESIGN-RULES "Seed data").
- Demos never fake UI: every frame is the real app against the real services.
- No new runtime dependencies; dev-time only (ffmpeg is a documented prerequisite for recording).
- Commits end with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.

## Review Focus

- Re-running a demo on a used database: the dashboard demo uses a fresh merchant per run, and the wallet demo reads Ana's balance instead of assuming it. Both specs must pass twice in a row.
- ffmpeg missing or input missing → `demo-gif.sh` exits non-zero with a clear message (tested).
- GIF weight: each GIF ≤ 4 MB so the README loads; the script test asserts the width and the GIF header, and the size is checked on the real output.
- The demo specs must not run in the normal `npm run e2e` / `npm test` suites (different `testDir`), and dashboard lint/typecheck must cover them.
- README ports: the dashboard is on `:8412`, not `:8413` (a known typo, fixed here).

---

### Task 1: `scripts/demo-gif.sh` (webm → GIF)

**Files:**
- Create: `scripts/demo-gif.sh`, `scripts/demo-gif.test.sh`

**Interfaces:**
- Produces: `scripts/demo-gif.sh <input.webm> <output.gif> [width=960] [fps=10]`; exit 0 on success, 2 on usage or missing input, 3 when ffmpeg is not on PATH.

- [ ] **Step 1: Write the failing test** `scripts/demo-gif.test.sh`. It generates a 2 s `testsrc` 1280x720 webm in a temp dir with ffmpeg, then asserts:
  - `demo-gif.sh in.webm out.gif 640 8` exits 0, `out.gif` starts with `GIF89a`, and `ffprobe` reports width 640.
  - A missing input exits 2 and prints `input not found` on stderr.
  - `PATH` with no ffmpeg exits 3 and prints `ffmpeg is required`.
- [ ] **Step 2: Run** `bash scripts/demo-gif.test.sh` → FAIL (script missing).
- [ ] **Step 3: Implement.** Use `set -euo pipefail`. Pass 1 is `palettegen=stats_mode=diff`. Pass 2 is `paletteuse=dither=bayer:bayer_scale=5:diff_mode=rectangle`, with `fps=<fps>,scale=<width>:-1:flags=lanczos` and `-loop 0`. Generate the palette in a `mktemp -d` dir and remove it on exit.
- [ ] **Step 4: Run** the test → PASS.
- [ ] **Step 5: Commit** `feat(demo): script to turn recorded videos into GIFs`.

### Task 2: Merchant dashboard demo

**Files:**
- Create: `apps/dashboard/demo/dashboard.demo.ts`, `apps/dashboard/playwright.demo.config.ts`
- Modify: `apps/dashboard/package.json` (script `"demo": "playwright test -c playwright.demo.config.ts"`)
- Output: `docs/images/demo-dashboard.gif`

**Interfaces:**
- Consumes: `createMerchant`, `payments`, `capturedCardPayment` from `apps/dashboard/e2e/sandbox.ts`; `scripts/demo-gif.sh`.

- [ ] **Step 1:** Config: `testDir: "demo"`, `testMatch: "*.demo.ts"`, 1 worker, viewport and video 1280x720, `video: "on"`, `launchOptions.slowMo: 250`, timeout 120 s, baseURL as in the e2e config.
- [ ] **Step 2:** Spec `records the merchant dashboard`:
  - Seed a fresh merchant `Livraria Aurora (sample)` with 5 payments:
    - Pix R$ 45,90 pending
    - Pix R$ 89,00 paid via `/sandbox/pix/<txid>/pay`
    - card R$ 120,00 captured
    - card R$ 64,50 authorized only
    - card R$ 210,00 declined (`4000000000070005`)
  - Then, on screen: sign in with the key → the payments list → open the R$ 120,00 order → refund R$ 20,00 and assert `Refunded R$ 20,00.` → the API keys page → create the key `Checkout server` and assert it is shown once.
  - Pause briefly (`page.waitForTimeout`) on each screen so a viewer can read it.
  - After closing the page, run `demo-gif.sh` on `page.video().path()` → `docs/images/demo-dashboard.gif` (width 960, fps 10).
- [ ] **Step 3:** Run `npm run demo` against the running stack → PASS, GIF written; run it again → PASS. Check that the size is ≤ 4 MB and open frames with ffmpeg to inspect them.
- [ ] **Step 4:** `npm run lint && npm run typecheck && npm test` → green, and `npm run e2e -- --list` does not list the demo.
- [ ] **Step 5: Commit** `feat(dashboard): recorded demo of the merchant dashboard`.

### Task 3: Wallet app demo

**Files:**
- Create: `apps/mobile/e2e/demo/wallet.demo.ts`, `apps/mobile/e2e/playwright.demo.config.ts`
- Modify: `apps/mobile/e2e/package.json` (script `demo`), `apps/mobile/e2e/README.md` (Demo section)
- Output: `docs/images/demo-wallet.gif`

- [ ] **Step 1:** Config: reuse the build check and webServer from `playwright.config.ts`. Export them from a small shared module instead of copying them, if that stays simple. `testDir: "demo"`, viewport and video 390x844, `video: "on"`, slowMo 250.
- [ ] **Step 2:** Spec `records Ana sending Pix to Bruno`:
  - Sign in as Ana (CPF `52998224725`, `vintem-sandbox`) and read her balance.
  - Send R$ 12,34 to `bruno.souza@example.com`, then confirm and see the receipt.
  - Back on home, the balance is exactly 1234 lower and the statement starts with "Pix sent · Bruno Souza".
  - Open Receive to show the keys.
  - Convert the video to `docs/images/demo-wallet.gif` (width 390, fps 10).
- [ ] **Step 3:** Run `npm run demo` twice → PASS; GIF ≤ 4 MB; inspect the frames.
- [ ] **Step 4:** `npm run typecheck` green; `npm test -- --list` excludes the demo.
- [ ] **Step 5: Commit** `feat(mobile): recorded demo of the wallet app`.

### Task 4: README — demos, Mermaid diagrams, port fix

**Files:**
- Modify: `README.md`

- [ ] **Step 1:** Add a "Demo" section under the intro with the two GIFs, alt text describing each flow, and one paragraph: "Recorded by Playwright against `docker compose up`; to record again: `npm run demo` in `apps/dashboard` / `apps/mobile/e2e` (needs ffmpeg)".
- [ ] **Step 2:** Replace the ASCII diagram with:
  - A Mermaid `flowchart LR`: merchant, dashboard, payments, ledger, wallet, Flutter app, the three DBs, outbox → Kafka `vintem.payments.v1` → webhook consumer → dispatcher → merchant endpoint, and the OTel → Tempo/Prometheus → Grafana path.
  - A `sequenceDiagram` for "card capture → refund webhook": API key auth, idempotency check, PENDING operation, ledger post with the operation id as key, outbox row in the same transaction, relay → Kafka → webhook delivery, signed POST, retry with backoff.
- [ ] **Step 3:** Render both blocks with mermaid-cli (`npx -y -p @mermaid-js/mermaid-cli mmdc -i <block>.mmd -o /tmp/x.svg`) → no parse errors. Look at the SVGs.
- [ ] **Step 4:** Fix "merchant dashboard on `http://localhost:8413`" → `8412`.
- [ ] **Step 5: Commit** `docs: demo GIFs and Mermaid diagrams in the README`.

### Task 5: Verify and open the PR

- [ ] Full suite: `./gradlew build`, dashboard `lint/typecheck/test/build`, `bash scripts/demo-gif.test.sh`, mobile `flutter analyze && flutter test`.
- [ ] §10 self-review. Inspect GIF frames at both widths for leftover test data, wrong labels, or unreadable text.
- [ ] Copy this plan to `docs/plans/`, push, and open the PR `[X2a] ...`.
