# U5 — Vintém wallet app on Urdume Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** The Vintém wallet app (`vintem/apps/mobile`) drops its local theme and widgets for the Urdume kit and gets a richer, clearer UI: a home screen with a balance card and quick actions, a statement grouped by day with an icon per type, a Pix flow with visible steps and a receipt screen, and icon navigation.

**Architecture:** Urdume is vendored into `apps/mobile/packages/urdume` at a pinned commit (`UPSTREAM.md` records it) and used as a path dependency. A git dependency cannot work here: `heitorschleder/urdume` is private, CI's `GITHUB_TOKEN` cannot read it, and sessions may not create secrets. A signed-in `AccountShell` owns the account data (`AccountModel`, a `ChangeNotifier`) and three tabs (Home, Statement, Keys). Under 840 px wide they sit in a bottom `NavigationBar`, and from 840 px in a `NavigationRail`. The Send → Confirm → Receipt screens get a shared `PixSteps` header.

**Tech Stack:** Flutter 3.50.1 (fvm), `material_ui`, Urdume 0.1.0 (`flutter_lucide` 1.84.0), Playwright e2e on the web build.

**Spec:** `docs/superpowers/specs/2026-11-29-portfolio-roadmap-design.md`, backlog item U5, `docs/DESIGN-RULES.md` "Visual richness".

## Global Constraints

- Flutter 3.50.1 pinned in `.fvmrc`; CI uses the same version.
- Money is integer centavos; formatting comes from Urdume (`formatBrl`, `formatAmount`, `parseAmount`, `AmountInputFormatter`).
- One icon set: Lucide via Urdume (`LucideIcons`, `UrdumeIcon`), sizes from `UrdumeIconSize`. An icon never carries meaning alone: it sits next to a label or has an accessible name.
- Every signed-in screen shows the "Sandbox" label. No button without a backend. No emoji, gradients or invented figures.
- Transitions ≤ 200 ms (`UrdumeTokens.durationFast`); respect `MediaQuery.disableAnimations`.
- Public text in English. Commits end with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.
- The PR body includes before/after screenshots at 390 and 1440 px and the re-recorded `docs/images/demo-wallet.gif`. "Visual richness" is copied into the repo's `CLAUDE.md`.

## Review Focus

1. Idempotent retry after a 503 on Confirm must keep working: the same key and fields locked. The existing `confirm_transfer_test.dart` tests stay green unchanged except for imports.
2. A 401 on any tab, or while switching tabs, ends the session and drops pushed screens. Test: the shell gets a 401 on `statement()` after a pull-to-refresh on the Statement tab, and the user lands on sign in.
3. Switching tabs must not refetch or lose loaded pages. Test: load more on Statement, go to Home and back, and the older line is still shown with `statementCursors == [null, 9]`.
4. Long names, keys and amounts at 390 and 1440 px must not overflow (existing long-name tests carried over to the shell).
5. A holder with no movements and no keys: both tabs show an `EmptyState` with a next step, never a blank panel.

---

### Task 1: Vendor Urdume and move theme and shared widgets onto it

**Files:**
- Create: `apps/mobile/packages/urdume/` (`lib/`, `pubspec.yaml`, `LICENSE`, `UPSTREAM.md`) from urdume `45f154a` (`git -C ~/projects/portfolio/urdume archive 45f154a lib pubspec.yaml LICENSE | tar -x -C …`)
- Create: `apps/mobile/tool/vendor_urdume.sh <ref>`: refreshes the copy from a local urdume clone (`URDUME_DIR`, default `../../../urdume`) and rewrites `UPSTREAM.md`
- Create: `apps/mobile/lib/widgets/wallet_app_bar.dart`: `WalletAppBar({required Widget title, Widget? trailing, bool automaticallyImplyLeading = true})`, the kit's `ScreenAppBar` with `badge: const SandboxLabel()`
- Modify: `pubspec.yaml` (`urdume: {path: packages/urdume}`), `app.dart` (`theme: buildUrdumeTheme(UrdumePalette.vintem)`), every screen (imports; `Tokens.space*` → `UrdumeTokens.space*`; colours → `UrdumePalette.of(context)`)
- Delete: `lib/theme.dart`, `lib/money.dart`, `lib/widgets/layout.dart`, `lib/widgets/notice.dart`, `lib/widgets/sandbox_label.dart`, `test/money_test.dart` (the kit's own tests cover money)

- [ ] Step 1: Vendor the kit, add the path dependency, `fvm flutter pub get`.
- [ ] Step 2: Swap imports and tokens; delete the local copies. `fvm flutter analyze` is clean.
- [ ] Step 3: `fvm flutter test`: all existing tests pass. The only expected change is the formatter: Urdume refuses a 10th digit (keeps the old value) instead of truncating. No wallet test depends on truncation once `money_test.dart` is gone.
- [ ] Step 4: Commit `refactor: wallet uses the vendored Urdume kit for theme, money and shared widgets`.

### Task 2: Statement rows with an icon per type

**Files:** Modify `lib/widgets/statement_list.dart`; Test `test/widgets/statement_list_test.dart`

**Interfaces:** Produces `TransactionKind kindOf(StatementLine line)` and `List<Widget> statementGroups(List<StatementLine> lines, {DateTime? now})` (unchanged signature). It also produces `ProcessingTransferRow`, now a `TransactionTile(kind: pixOut, pending: true, title: 'Pix to <name>', trailingCaption: HH:mm)`.

- [ ] Step 1: Failing tests:
  - `kindOf` maps `PIX_SENT`→`pixOut`, `PIX_RECEIVED`→`pixIn`, `OTHER`→`other`, and an unknown kind→`other`.
  - A day group renders `TransactionTile`s.
  - The semantics label starts `Pix sent, Pix sent, Bruno Souza, money out, R$ 10,00`, because the kit reads the kind first.
  - An `OTHER` IN line is `+` and green with the `arrow_left_right` icon.
- [ ] Step 2: Implement with `TransactionTile(kind: kindOf(line), incoming: line.direction == Direction.incoming, title: line.title, subtitle: line.counterpartyName, amountMinor:, trailingCaption: time)`.
- [ ] Step 3: Update `home_test.dart` semantics regexes to the kit's order. Tests are green. Commit.

### Task 3: Account shell, tabs and home with balance card and quick actions

**Files:**
- Create: `lib/account_model.dart`, `class AccountModel extends ChangeNotifier`:
  - Constructor: `AccountModel(Session session)`.
  - Fields: `Me? me`, `List<StatementLine> lines`, `List<Transfer> pending`, `int? nextBefore`, `ApiProblem? loadError`, `bool loadingMore`, `ApiProblem? moreError`.
  - Methods: `Future<void> load()` and `Future<void> loadMore()`.
  - Logic is moved from `HomeScreen`, with the same 401 handling.
- Create: `lib/screens/account_shell.dart`, `AccountShell`:
  - Owns the model and `int tab` (0 Home, 1 Statement, 2 Keys).
  - The app bar shows `UrdumeAvatar(name, size: sm, decorative: true)` and the holder name. Trailing: a `TextButton.icon(log_out, 'Sign out')`.
  - Navigation: a `NavigationBar` under 840 px, a `NavigationRail` (labels shown) from 840 px.
  - Destinations: Home (`house`), Statement (`receipt_text`), Keys (`key_round`).
  - Tabs are kept in an `IndexedStack` so scroll and pages survive.
- Create: `lib/screens/home_tab.dart`:
  - `BalanceCard(balanceMinor: me.balanceMinor)`, then a `QuickActionBar`.
  - Quick actions: Send Pix (`send`) pushes `SendScreen` and reloads on return. Receive (`qr_code`) pushes `ReceiveScreen`. My keys (`key_round`) switches to tab 2. Statement (`receipt_text`) switches to tab 1.
  - Then the "Processing" section if any.
  - Then "Recent activity": the first 5 lines via `statementGroups`, and a `TextButton.icon(arrow_right, 'See full statement')` when there are more lines.
  - With no lines: `EmptyState(icon: receipt_text, title: 'No movements yet', message: 'Pix you send or receive appears here.', action: OutlinedButton.icon(qr_code, 'Receive Pix'))`.
- Create: `lib/screens/statement_tab.dart`: all lines grouped by day, Load more, pull to refresh, the same `EmptyState` without an action.
- Modify: `app.dart` (`AccountShell` replaces `HomeScreen`). Delete `lib/screens/home_screen.dart`.
- Test: `test/screens/home_test.dart` (rewritten for the shell), `test/screens/statement_tab_test.dart`.

- [ ] Step 1: Failing tests:
  - Loading, then the balance card reads `Balance, R$ 1.500,00`.
  - Four quick actions with button semantics.
  - "Statement" switches tabs; "My keys" switches tabs.
  - Recent activity is capped at 5, with "See full statement".
  - Empty state on home.
  - Rail at 1440, bottom bar at 390.
  - Review Focus 2: 401 on Statement refresh → sign in.
  - Review Focus 3: pages survive a tab switch.
  - The carried-over tests stay: error and retry, pull to refresh, sign out, wide-window alignment, long names at both widths.
- [ ] Step 2: Implement the model, shell and tabs.
- [ ] Step 3: Analyze and tests green. Commit `feat: account shell with tabs, balance card and quick actions`.

### Task 4: Keys tab

**Files:** Create `lib/screens/keys_tab.dart`, `lib/widgets/pix_key_row.dart` (`PixKeyRow({required PixKey pixKey, required VoidCallback onCopy})`, icon by type: CPF `id_card`, EMAIL `mail`, PHONE `smartphone`, RANDOM `key_round`; copy as `IconButton(copy, tooltip: 'Copy <keyName>')`). Modify `receive_screen.dart` to use `PixKeyRow`. Test `test/screens/keys_tab_test.dart`.

- [ ] Step 1: Failing tests:
  - The Keys tab shows the avatar, the name, and "Your Pix keys" with one row per key.
  - The copy button writes the key to the clipboard, with snackbar "Email key copied.".
  - "Receive with a code" (`qr_code`) pushes `ReceiveScreen`.
  - No keys: `EmptyState(icon: key_round, title: 'No Pix keys', message: 'This sample account has no Pix keys, so others cannot send to it by key. Create a code to receive.')`.
  - The `receive_test` copy tests still pass (button semantics "Copy Email key").
- [ ] Step 2: Implement. Tests green. Commit.

### Task 5: Pix flow steps and receipt

**Files:**
- Create: `lib/widgets/pix_steps.dart`, `PixSteps({required int current})` with `current` 0–2:
  - Steps: Recipient (`user_round`), Amount (`banknote`), Receipt (`receipt_text`).
  - Done steps show `check`; the current step is in the accent colour.
  - The whole row is one semantics node: `Step 2 of 3: Amount`.
- Modify: `send_screen.dart` (`PixSteps(current: 0)`, field prefix icon `at_sign`, Continue with `arrow_right`).
- Modify: `confirm_transfer_screen.dart` (`PixSteps(current: 1)`, recipient row with `UrdumeAvatar`).
- Modify: `receipt_screen.dart`:
  - `PixSteps(current: 2)`.
  - A 48 px circle with `circle_check` on `successBg`, or `clock` on `warningBg` while pending.
  - `StatusChip('Completed', tone: success)` or `StatusChip('Processing', tone: warning, icon: clock)`.
  - The recipient with an avatar.
- Test: `test/widgets/pix_steps_test.dart`, `receipt_test.dart`, `send_test.dart`.

- [ ] Step 1: Failing tests:
  - Step semantics on each of the three screens.
  - The receipt shows "Completed" or "Processing" chips with the matching header.
  - Done still pops to home.
- [ ] Step 2: Implement. All tests are green, including the confirm 503 tests (Review Focus 1). Commit.

### Task 6: Sign-in mark, e2e, screenshots, GIF, docs

**Files:**
- Create: `lib/widgets/vintem_mark.dart`, a `CustomPainter` port of `apps/dashboard/components/VintemMark.tsx` (same 24×24 geometry, accent colour, excluded from semantics). It is used on sign-in next to "Vintém" and in the shell app bar on wide windows.
- Sign-in fields get prefix icons (`id_card`, `lock`).
- Modify: `e2e/wallet.spec.ts`, `e2e/helpers.ts`, `e2e/demo/wallet.demo.ts`: new names (balance group label, tabs). The suite captures every screen.
- Docs:
  - `docs/screenshots/wallet/{before,after}` hold the 390 and 1440 px pairs.
  - `docs/images/demo-wallet.gif` is re-recorded.
  - `apps/mobile/README.md` (layout, kit, vendoring).
  - New `docs/adr/0014-wallet-on-urdume.md`.
  - `CLAUDE.md` gets the "Visual richness" section.
  - `.github/workflows/ci.yml` unchanged (path dependency needs no access).
  - `docs/plans/` gets a copy of this plan.

- [ ] Step 1: Mark plus sign-in icons, with a widget test that the mark is excluded from semantics and the title reads "Vintém". Commit.
- [ ] Step 2: `fvm flutter build web --pwa-strategy=none --dart-define=WALLET_URL=http://localhost:8413`, then `npm test` in `e2e`, all green at 390 and 1440. Copy the screenshots to `docs/screenshots/wallet/after`.
- [ ] Step 3: `npm run demo` re-records the GIF. Inspect both images.
- [ ] Step 4: Docs, ADR and CLAUDE.md. `fvm flutter build apk --debug` works. Commit.
