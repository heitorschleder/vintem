# P7 — Vintém runs on a current Mac — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** The wallet app builds for the iOS simulator with Xcode 27.2, the README ports are right, and the stack is reachable only from the developer's machine.

**Architecture:** No new code paths. Toolchain pin moves to the newest stable Flutter, the app follows Flutter's move of Material/Cupertino into the `material_ui` / `cupertino_ui` packages, and `compose.yaml` binds every published port to `127.0.0.1` (ADR 0012, same rule ADR 0009 set for Grafana/Prometheus).

**Tech Stack:** Flutter 3.50.1 / Dart 3.14 (fvm), Xcode 27.2, iOS simulator runtime 27.0, Docker Compose.

**Spec:** `docs/superpowers/specs/2026-11-29-portfolio-roadmap-design.md`; backlog item P7 in `docs/superpowers/plans/2026-11-29-roadmap-backlog.md`.

## Global Constraints

- Flutter via fvm, version pinned in `apps/mobile/.fvmrc`; CI's `flutter-version` must equal it.
- Everything runs locally with `docker compose up`; no cloud.
- Public text in English. Every commit ends with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.
- The owner's running stack stays up after the session (`docker compose up -d`).

## Review Focus

- Simulator and Android emulator still reach the wallet after the loopback binding (`localhost`, `10.0.2.2`) → verified by a simulator launch and the web e2e suite on `localhost`.
- Webhooks to a receiver on the host (`host.docker.internal`) are outbound from the container → unaffected by the binding; stated in ADR 0012.
- Analyzer treats deprecation infos as fatal in CI → `flutter analyze` must report "No issues found!".
- A physical phone on the LAN can no longer reach the wallet → documented in `apps/mobile/README.md`.
- README "Run locally" dashboard port: already `:8412` on main (fixed by X2a); verify, do not re-edit.

---

### Task 1: Flutter 3.50.1 and iOS 15 target

**Files:**
- Modify: `apps/mobile/.fvmrc` (`3.50.1`), `apps/mobile/pubspec.yaml` (`sdk: ^3.14.0`, add `material_ui`, `cupertino_ui`), `apps/mobile/pubspec.lock`, `apps/mobile/analysis_options.yaml` (exclusions added by the new `pub get`)
- Modify: `apps/mobile/ios/Runner.xcodeproj/project.pbxproj` (3 × `IPHONEOS_DEPLOYMENT_TARGET = 15.0`), `apps/mobile/ios/Flutter/AppFrameworkInfo.plist` (`MinimumOSVersion` 15.0)
- Modify: every `lib/` and `test/` import of `package:flutter/material.dart` → `package:material_ui/material_ui.dart`; `lib/theme.dart` imports `CupertinoPageTransitionsBuilder` from `package:cupertino_ui/cupertino_ui.dart`
- Modify: `.github/workflows/ci.yml` (`flutter-version: 3.50.1`, plus a `flutter build apk --debug` step on Java 17)
- Modify: `apps/mobile/android` to the Flutter 3.50.1 template versions (Gradle 9.5.0, AGP 9.3.1, Kotlin 2.4.20, Java 17); Flutter refuses Gradle below 9.3.1

- [ ] **Step 1:** `fvm install 3.50.1`, pin it, raise the target; run `fvm flutter build ios --simulator --debug` → FAILS on `CupertinoPageTransitionsBuilder` not found (the failing check).
- [ ] **Step 2:** Add the packages, migrate imports.
- [ ] **Step 3:** `fvm flutter analyze` → "No issues found!"; `fvm flutter test` → all pass.
- [ ] **Step 4:** `fvm flutter build ios --simulator --debug` → "✓ Built build/ios/iphonesimulator/Runner.app"; install and launch on an iPhone 17 simulator, screenshot the sign-in screen.
- [ ] **Step 5:** `fvm flutter build apk --debug` → "✓ Built build/app/outputs/flutter-apk/app-debug.apk". Note: the Flutter tool removes `MinimumOSVersion` from `AppFrameworkInfo.plist` and migrates the Runner to UIScene; the pbxproj target is what governs. Commit.

### Task 2: Loopback-only ports

**Files:**
- Modify: `compose.yaml` (ledger, payments, wallet, dashboard: `"127.0.0.1:${X_PORT:-…}:…"`)
- Create: `docs/adr/0012-loopback-only-ports.md`; Modify: `docs/adr/0009-observability.md` (pointer), `README.md` (Run locally note, ADR index, Flutter version), `apps/mobile/README.md` (version, iOS 15, physical-phone note)

- [ ] **Step 1:** Before the change, `docker compose ps` shows `8410-8413` on all interfaces and `curl <LAN-IP>:8413/actuator/health` answers (the failing check).
- [ ] **Step 2:** Edit compose; `docker compose up -d`.
- [ ] **Step 3:** `docker compose ps` shows `127.0.0.1:` for every published port; `curl 127.0.0.1:<p>` and `curl localhost:<p>` answer; `curl <LAN-IP>:<p>` is refused (`000`).
- [ ] **Step 4:** Web e2e (`apps/mobile/e2e`, `npx playwright test`) against the stack on `localhost:8413`.
- [ ] **Step 5:** Docs, ADR; `./gradlew build`, dashboard `npm test`; commit.
