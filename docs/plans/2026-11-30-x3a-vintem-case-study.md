# X3a Vintém case study and study guide Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Give Vintém an English case study a hiring manager can read in ten minutes, and bring the Portuguese study guide up to date so the owner can defend every part of the project.

**Architecture:** Docs only, in `heitorschleder/vintem`. New `docs/case-study.md` (English); edit `docs/how-it-works.pt-BR.md` (pt-BR); link the case study from the README. Every claim cites code, a test, an ADR or a measured number that already exists in the repo.

**Tech Stack:** Markdown, Mermaid (GitHub-rendered), the mermaid-cli cached locally for a render check.

**Spec:** `docs/superpowers/specs/2026-11-29-portfolio-roadmap-design.md` (§2 "Sinais de senioridade", anti-goal "código que o dono não consegue explicar")

## Global Constraints

- Public text in English; the study guide in Portuguese.
- No reference-company names, logos or visuals (the case study must not name the companies the spec lists as references).
- `docs/DESIGN-RULES.md` §7: no marketing copy, no filler, never fabricate data. Every number comes from `README.md` or `docs/load-test.md`.
- No new diagrams that repeat the README's; the case study links to them.
- The README keeps "Built with AI under the direction and review of Heitor Schleder".

## Review Focus

- A class, test or file named in either doc that does not exist (renamed since it was written) → the check in Task 3 greps every backticked `*Test`, `*Repository`, `*Service` etc. name against the source tree.
- A number in the case study that differs from the README/load-test (latencies, rates, attempt counts) → Task 3 lists each number and its source line.
- A relative link that breaks on GitHub → Task 3 resolves every relative link in both docs.
- The guide's intro says it covers only ledger and payments while it also covers dashboard and wallet → Task 2 rewrites the intro with a map.
- The guide still describes the lockout as working before the P6F fix → Task 2 adds the race and its fix.

---

### Task 1: `docs/case-study.md`

**Files:**
- Create: `docs/case-study.md`
- Modify: `README.md` (one line next to the study-guide link)

Sections, in this order (headings fixed, body is the writer's):
1. **The problem** — what a payments sandbox for Brazilian merchants needs to get right: money moves once, never negative, never lost when a dependency is down. Scope and non-goals (no real money, sandbox processor).
2. **What I built** — services/apps table with one line each, link to README Demo and Architecture.
3. **Decisions that carry the system** — 5 decisions, each: context, choice, alternative rejected, consequence, ADR link: stored balances + ordered row locks (0002); idempotency at two layers, operation id as ledger key (0003/0004); transactional outbox + Kafka, webhooks from the stream (0005/0007); dashboard as BFF, key never in the browser (0010); opaque session tokens + throttle (0011).
4. **How I know it works** — the concurrency/outage tests by name with their numbers (20 debits vs 10, 10 refunds of 30 vs 100 → 3, 10 transfers of R$ 200 from R$ 1.000 → 5, ledger outage mid-capture), ledger audit.
5. **What the load test found** — the table's 4 rows, the two defects and the hot-account limit, with fixes.
6. **What review caught** — the bugs found by independent review after merge-ready code: sign-in lockout bypass (P6F), webhook ordering and card fingerprint in idempotency (P3F), 500 on vanished key row (P5F), Grafana bound to all interfaces (P4F). Each: symptom, cause, fix, test.
7. **Limits and next steps** — hot account, SSRF in sandbox, velocity rule race, API-key login, in-memory app session; all already stated in ADRs/guide.
8. **How this was built** — AI under direction and review; plans in `docs/plans/`.

- [ ] Step 1: Write the file.
- [ ] Step 2: Add `Case study: [docs/case-study.md](docs/case-study.md).` to the README beside the study-guide line.
- [ ] Step 3: Commit `docs: case study`.

### Task 2: Study guide update

**Files:** Modify `docs/how-it-works.pt-BR.md`

- [ ] Step 1: Replace the intro (lines 1–4) with a scope that covers all parts and a "Mapa" table: parte → pasta → seção do guia → ADRs.
- [ ] Step 2: Add "Roteiro de 5 minutos" — how to present Vintém in an interview, in order, pointing to sections.
- [ ] Step 3: In "Sessão", add the P6F race: `SELECT … FOR UPDATE` on a missing row locks nothing (25 × 401 for a limit of 5), fix = `INSERT … ON CONFLICT DO NOTHING` then lock, `reset` zeroes instead of deleting; and the 429's dummy BCrypt now runs after commit. Tests: `SignInThrottleConcurrencyTest`, `LockedSignInTest`.
- [ ] Step 4: In "Webhooks", one paragraph on per-batch ordering (P3F) pointing to ADR 0007.
- [ ] Step 5: Commit `docs: study guide map, interview script and P3F/P6F fixes`.

### Task 3: Verification

- [ ] Step 1: Every backticked Java identifier ending in `Test`, `Repository`, `Service`, `Resumer`, `Relay`, `Filter`, `Dispatcher`, `Fanout`, `Listener`, `Engine`, `Validator` in both docs exists: `grep -rl "class <Name>" services libs` non-empty for each.
- [ ] Step 2: Every relative link in both docs resolves to a file.
- [ ] Step 3: Numbers in the case study match their source lines in README / load-test.
- [ ] Step 4: Any Mermaid block renders with the cached mermaid-cli (only if one is added).
- [ ] Step 5: `./gradlew build` not required (no code change); CI runs anyway.
