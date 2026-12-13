# P14 — Vintém payment links Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A merchant creates a payment link (amount, description, optional expiry) in the dashboard; a buyer opens the public page `/pay/<id>` and pays it once, by Pix (QR rendered locally from the BR Code, payable by the Vintém wallet, E1) or by card; the link then shows as paid and `payment_link.paid` goes to the merchant's webhooks.

**Architecture:** A `payment_link` table in payments plus `payment.payment_link_id`. A link owns at most one open Pix charge (reused while valid). Card on a link authorizes and reserves the full capture in **one** transaction, under the link's row lock, so two buyers can never both pay. The link turns PAID inside `OperationCompleter.apply` (same transaction as the CAPTURE / PIX_SETTLEMENT), which also queues `payment_link.paid` through the existing outbox, so the sandbox bank, the wallet rail, the card path and the pending-operation resumer all mark it the same way. Public read/pay endpoints live under `/public/` (no credential); the dashboard serves `/pay/[id]` outside the signed-in layout.

**Tech Stack:** Java 21, Spring Boot 3, JdbcClient, Flyway, Testcontainers; Next.js 16 + trama 0.2.0 (vendored); `qrcode` npm package (matrix only; SVG drawn by our component); Playwright.

**Spec:** `docs/superpowers/plans/2026-11-29-roadmap-backlog.md` item P14; `docs/DESIGN-RULES.md`.

## Global Constraints

- Branch `p14-payment-links` from vintem `main` (P13 is open on `p13-reports`; P14 does not depend on it — keep changes in new files where possible to keep the later merge small).
- Money in integer minor units, BRL only (`unsupported-currency` otherwise). Amount ≤ `PaymentLimits.MAX_AMOUNT_MINOR`.
- Flyway migration `V14__payment_links.sql` (P13 adds none).
- Problems use `https://vintem.dev/problems/<slug>`; new slugs: `payment-link-not-found` (404), `payment-link-paid` (409), `payment-link-expired` (409), `payment-link-payment-in-progress` (409).
- Public text in English; `docs/how-it-works.pt-BR.md` section in Portuguese. ADR `0023-payment-links.md`.
- Commits end with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.
- No external service for the QR: the dashboard computes the matrix in-process.

## Review Focus

1. Card and Pix racing for one link (buyer pays the QR while another pays by card) → exactly one succeeds; the Pix charge is expired under its row lock by the card path. Test: `PaymentLinkConcurrencyTest.cardAndWalletRacingPayOnce`.
2. Two card payments at once on one link → one capture, the other `payment-link-payment-in-progress` or `payment-link-paid`. Test: `PaymentLinkConcurrencyTest.twoCardsPayOnce`.
3. Ledger down during the card capture → buyer sees "processing", the link stays OPEN but blocked, and the resumer later marks it PAID with the webhook. Test: `PublicPaymentLinkApiTest.cardCaptureFinishedByResumerPaysLink` (stop ledger via `LedgerOutageTest` pattern, or skip if the pattern is not reusable and cover by calling `completer.complete` on the pending op).
4. Link expiring while a Pix charge is open → the Pix charge never outlives the link (`pix_expires_at = min(now+30m, link.expiresAt)`). Test: `PublicPaymentLinkApiTest.pixChargeNeverOutlivesLink`.
5. Public page leaks nothing private: public view has no merchant id, risk data, payment ids or API data. Test: `PublicPaymentLinkApiTest.publicViewHidesInternals`.

---

### Task 1: Schema, link model, merchant API

**Files:**
- Create: `services/payments/src/main/resources/db/payments/V14__payment_links.sql`
- Create: `services/payments/src/main/java/dev/vintem/payments/link/{PaymentLink,PaymentLinkStatus,PaymentLinkRepository,PaymentLinkService,PaymentLinkController,CreatePaymentLinkRequest,PaymentLinkView,PaymentLinkPage,PaymentLinkProperties}.java`
- Modify: `error/PaymentException.java` (4 factories), `payments.yml` (`vintem.payments.links.public-base-url: ${PAYMENTS_LINK_BASE_URL:http://localhost:8412/pay/}`), `RuntimeConfig`/`PaymentsApplication` if properties need registering (follow how `PixProperties` is enabled).
- Test: `services/payments/src/test/java/dev/vintem/payments/link/PaymentLinkApiTest.java`

**Interfaces:**
- Table `payment_link(id uuid pk, merchant_id uuid not null references merchant, amount_minor bigint check > 0, currency char(3), description varchar(200), expires_at timestamptz null, status varchar(10) check in ('OPEN','PAID'), payment_id uuid null references payment, paid_at timestamptz null, created_at timestamptz)`, index `(merchant_id, created_at desc, id desc)`; `ALTER TABLE payment ADD payment_link_id uuid references payment_link` + partial index on it where not null.
- `PaymentLink(UUID id, UUID merchantId, long amountMinor, String currency, String description, Instant expiresAt, PaymentLinkStatus status, UUID paymentId, Instant paidAt, Instant createdAt)` with `PaymentLinkStatus statusAt(Instant now)` → `EXPIRED` when OPEN and `now >= expiresAt`.
- `PaymentLinkStatus { OPEN, PAID, EXPIRED }` (EXPIRED never stored).
- `PaymentLinkView(UUID id, String url, PaymentLinkStatus status, long amountMinor, String currency, String description, Instant expiresAt, UUID paymentId, Instant paidAt, Instant createdAt)`; `static of(PaymentLink, Instant now, String baseUrl)`; `url = baseUrl + id`.
- `CreatePaymentLinkRequest(@Positive @Max(MAX) long amountMinor, @NotNull @Pattern("[A-Z]{3}") String currency, @NotBlank @Size(max=200) String description, Instant expiresAt)`.
- Repository: `insert`, `findById`, `lockById(UUID)` (FOR UPDATE), `page(merchantId, PaymentLink startingAfter, int limit)`, `Optional<PaymentLink> markPaid(UUID paymentId, Instant now)` (`UPDATE payment_link SET status='PAID', payment_id=:p, paid_at=:now WHERE id=(SELECT payment_link_id FROM payment WHERE id=:p) AND status='OPEN' RETURNING *`), `attach(UUID paymentId, UUID linkId)`.
- Endpoints (merchant auth): `POST /payment-links` → 201 view; `GET /payment-links?limit=20&startingAfter=` → `{data, hasMore}`; `GET /payment-links/{id}` → view (other merchant's → 404 `payment-link-not-found`).

- [ ] **Step 1: Failing tests** in `PaymentLinkApiTest extends PaymentsTestBase`:
  - `createsAnOpenLink`: POST `{amountMinor:4990,currency:"BRL",description:"Cesta de Natal",expiresAt:now+7d}` → 201, `status=OPEN`, `url` ends with `/pay/<id>`, `paymentId` null.
  - `expiryMustBeInTheFutureAndWithinAYear`: past → 422 `validation`; now+366d → 422.
  - `onlyBrl`: `USD` → 422 `unsupported-currency`.
  - `listsNewestFirstWithCursor`: create 3, `limit=2` → 2 newest, `hasMore=true`; `startingAfter=<second>` → the third.
  - `expiredLinkReadsExpired`: create with expiresAt now+1h, advance `MutableClock` 2h → `status=EXPIRED`.
  - `anotherMerchantsLinkIsNotFound`: second merchant (use `TestMerchants`) GET → 404 `payment-link-not-found`.
- [ ] **Step 2:** `./gradlew :services:payments:test --tests '*PaymentLinkApiTest'` → FAIL (404 on route).
- [ ] **Step 3:** Implement migration, model, repository, service, controller (`@Tag(name="Payment links")`, `@Operation` summaries, like `PaymentController`). Link creation is not idempotency-keyed (like webhook endpoints): a duplicate link moves no money.
- [ ] **Step 4:** Tests pass.
- [ ] **Step 5:** Commit `payments: payment links (create, list, get)`.

### Task 2: Paying a link — Pix, card, link turns PAID, webhook

**Files:**
- Create: `link/PublicPaymentLinkController.java`, `link/PublicPaymentLinkView.java`, `link/PaymentLinkPayments.java` (service for the public flows), `link/LinkSettlement.java` (marks paid + event)
- Modify: `merchant/MerchantAuthFilter.java` (`/public/` passes through; javadoc), `payment/PaymentService.java`, `payment/OperationCompleter.java`, `payment/PaymentRepository.java` (`pendingPixOfLink`), README webhook event list.
- Test: `link/PublicPaymentLinkApiTest.java`, `link/PaymentLinkConcurrencyTest.java`, `webhook/WebhookFanoutTest` or a new `link/PaymentLinkWebhookTest.java`.

**Interfaces:**
- `GET /public/payment-links/{id}` → `PublicPaymentLinkView(UUID id, String merchantName, long amountMinor, String currency, String description, PaymentLinkStatus status, Instant expiresAt, Instant paidAt, Pix pix)`, `Pix(String copyPaste, Instant expiresAt)` = the open charge when status OPEN, else null.
- `POST /public/payment-links/{id}/pix` (no Idempotency-Key; reuse makes it idempotent) → 200 view with `pix` set. Under the link lock: OPEN and not expired, else `payment-link-paid` / `payment-link-expired`; reuse the link's PENDING Pix charge whose `pix_expires_at > now`, else create one via `PaymentService.createLinkPix(Merchant, PaymentLink, Instant now)` with expiry `min(now+30m, link.expiresAt)`.
- `POST /public/payment-links/{id}/card` (Idempotency-Key required, body `{card:{number,expMonth,expYear,cvc,holderName}}`) → 200 `{link: PublicPaymentLinkView, payment: {status, declineReason, last4}}`; `status` is CAPTURED, DECLINED or AUTHORIZED (capture still pending: ledger down → 503 is NOT returned to the buyer; respond 202 with `AUTHORIZED` so the page shows "processing").
- `PaymentService.chargeLinkByCard(Merchant m, String key, UUID linkId, CardDetails card, LinkHold hold) : IdempotentResponse` where `interface LinkHold { void check(Instant now); void approved(UUID paymentId, Instant now); }`. One transaction: idempotency claim → `hold.check` (locks link + its pending Pix charges FOR UPDATE, rejects if not OPEN, expired, or any link payment has a PENDING operation) → authorize (shared private `authorizeCard` extracted from `createCard`, same risk engine, events, metrics) → `links.attach` → if approved: `hold.approved` (expires the link's open Pix charges: `pix_expires_at = now`), insert pending CAPTURE for the full amount, `idempotency.attachOperation`; if declined: `idempotency.complete(201, response)`. Then `completer.complete(op)` outside the transaction; `LedgerUnavailableException` is caught by the public controller and answered from DB state. Idempotency route string: `"POST /public/payment-links/{id}/card"`.
- `LinkSettlement.paid(UUID paymentId, PaymentResponse payment, Instant now)` called from `OperationCompleter.apply` for CAPTURE and PIX_SETTLEMENT: `markPaid` and, when it returns a link, `outbox.append("payment_link.paid", payment, now, Map.of("paymentLink", PaymentLinkView.of(...)))`. A second settlement on an already PAID link logs a warning (no event).

- [ ] **Step 1: Failing tests** `PublicPaymentLinkApiTest`:
  - `publicViewHidesInternals`: GET public → has `merchantName` "Padaria Central (sample)" (whatever the seed name is), amount, status OPEN; JSON has no `merchantId`, `paymentId`, `risk` fields; no auth header needed.
  - `pixChargeIsReused`: POST pix twice → same `copyPaste`; the BR Code contains the amount `49.90`.
  - `sandboxBankPayingThePixPaysTheLink`: POST pix, txid from the merchant API's payment list (or `WalletRail.charge` by BR Code txid parse via `BrCode`), `POST /sandbox/pix/{txid}/pay` → public view `PAID`, merchant view `paymentId` set, `paidAt` set; POST pix again → 409 `payment-link-paid`.
  - `walletPayingThePixPaysTheLink`: same with `WalletRail.pay` from a `fundedWallet(10_000)`; ledger: merchant +4990.
  - `cardPaysTheLink`: POST card APPROVED → `payment.status=CAPTURED`, link PAID, merchant balance +amount.
  - `declinedCardLeavesLinkOpen`: `INSUFFICIENT_FUNDS` → `DECLINED`, link OPEN, then APPROVED with a new key → PAID.
  - `sameKeyReplays`: same Idempotency-Key twice → one capture (ledger balance moved once).
  - `cardExpiresTheOpenPixCharge`: POST pix, then card → PAID; sandbox bank paying the old txid → 422 `pix-charge-expired`.
  - `expiredLinkRefusesPayment`: advance clock past expiry → pix and card both 409 `payment-link-expired`.
  - `pixChargeNeverOutlivesLink`: link expires in 10 min → pix `expiresAt` == link `expiresAt`.
  - `unknownLink`: random id → 404 `payment-link-not-found`.
  - `paymentLinkPaidEventIsQueued`: after card pay, `outbox_message` has a row of type `payment_link.paid` whose payload has `paymentLink.status=PAID` and `payment.id` (query with `JdbcClient`, like `OutboxMigrationTest`).
  - `PaymentLinkConcurrencyTest.twoCardsPayOnce`: 6 threads, different keys, approved fresh cards → exactly one `CAPTURED`; merchant balance +amount once.
  - `PaymentLinkConcurrencyTest.cardAndWalletRacingPayOnce`: open the Pix charge, then race 1 wallet pay vs 1 card pay, 10 rounds on fresh links → each round exactly one money movement (merchant balance + amount per round).
- [ ] **Step 2:** Run → FAIL.
- [ ] **Step 3:** Implement per Interfaces. The public controller maps the stored card response by reading `id`, `status`, `declineReason`, `card.last4` from it.
- [ ] **Step 4:** All payments tests pass (`./gradlew :services:payments:test`). Regenerate the OpenAPI snapshot the way `OpenApiSnapshotTest` documents and commit `docs/openapi/payments.json`.
- [ ] **Step 5:** Commit `payments: pay a link by Pix or card; payment_link.paid`.

### Task 3: Dashboard — Payment links page

**Files:**
- Create: `apps/dashboard/app/(app)/payment-links/{page.tsx,CreateLinkForm.tsx,CopyLinkButton.tsx,actions.ts,actions.test.ts,payment-links.module.css}`, `apps/dashboard/lib/links.ts` + `links.test.ts`
- Modify: `app/(app)/NavLinks.tsx` (add `{ href: "/payment-links", label: "Payment links", icon: Link2 }` after Payments), `lib/types.ts` (`PaymentLink`, `PaymentLinkStatus`), `lib/problems.ts` (messages for the 4 slugs).

**Interfaces:**
- `lib/links.ts`: `EXPIRY_PRESETS = [{value:"none",label:"Never"},{"1h"},{"24h"},{"7d"},{"30d"}]`; `expiresAtFor(preset: string, now: Date): string | null | undefined` (undefined = unknown preset); `linkStatus(link: PaymentLink): { label, tone, icon }` (Open/Paid/Expired); `parseAmount` reuse whatever the refund form uses (`lib/payments.ts`).
- `createLink(_prev, form)` server action: validates amount/description/preset, `POST /payment-links`, `revalidatePath("/payment-links")`, returns `{status:"created", label: description, secret: url}`-like result — use a dedicated `{status:"done", message}` plus the new link highlighted in the table instead of `SecretReveal` (the URL is not a secret).
- Page: `PageHeader` "Payment links" with description; owner sees the create form in a `tr-panel`, viewer sees `ViewerNotice`; table columns Description, Amount (`tr-num`), Status (`StatusBadge`), Expires, Created (hidden narrow), actions: Copy link (client, `navigator.clipboard`, announces "Copied" via `aria-live`), Open (new tab), paid → link to `/payments/<paymentId>`. Empty state with `Link2` icon: "No payment links yet" + how to create one.

- [ ] **Step 1:** Vitest failing: `links.test.ts` (`expiresAtFor("24h", fixed)` = +24h ISO; `"none"` → null; `"x"` → undefined; `linkStatus` per status), `actions.test.ts` (mirrors `webhooks/actions.test.ts`: empty description → error; amount `0` → error; posts `{amountMinor: 4990, currency:"BRL", description, expiresAt}` for "49,90").
- [ ] **Step 2:** `npm test` → FAIL. **Step 3:** implement. **Step 4:** `npm run lint && npm run typecheck && npm test` green.
- [ ] **Step 5:** Commit `dashboard: Payment links page`.

### Task 4: Public pay page `/pay/[id]` with locally rendered QR

**Files:**
- Create: `apps/dashboard/app/pay/[id]/{page.tsx,PixPanel.tsx,CardForm.tsx,AutoRefresh.tsx,actions.ts,actions.test.ts,pay.module.css,not-found.tsx}`, `apps/dashboard/components/QrCode.tsx`, `apps/dashboard/lib/qr.ts` + `qr.test.ts`
- Modify: `package.json` (`qrcode` + `@types/qrcode`), `lib/types.ts` (`PublicPaymentLink`).

**Interfaces:**
- `lib/qr.ts`: `qrMatrix(text: string): boolean[][]` via `QRCode.create(text, { errorCorrectionLevel: "M" })`; `qrPath(matrix): string` — one SVG path of 1×1 squares (`M{x} {y}h1v1h-1z`), quiet zone 4 handled by the viewBox.
- `QrCode({ value, label })`: server component `<svg role="img" aria-label={label} viewBox="-4 -4 n+8 n+8" shape-rendering="crispEdges">` with white background rect and `fill="#000"` path (QR must be dark-on-light in both themes).
- Page: brand + Sandbox badge; merchant name, description, amount (large figure, token sizes only). OPEN: section "Pay with Pix" — no charge yet → form button "Show Pix code" (server action `startPix` → POST pix, `revalidatePath`); charge → QR, copy-paste code in a read-only field with Copy button, expiry time, text "Pay with any Pix app or the Vintém wallet (paste the code)", `AutoRefresh` (client, `router.refresh()` every 4 s while visible; stops when unmounted). Section "Pay by card": number, expiry MM/YY, CVC, name, hidden `idempotencyKey` (`randomUUID()` at render) → `payByCard` action → result: approved → page re-renders PAID; declined → `Notice tone="error"` "The card was declined (insufficient funds). Try another card or pay with Pix."; AUTHORIZED → "Payment received and being processed. This page updates when it is confirmed." Sandbox hint lists `4111 1111 1111 1111`. PAID: success notice "Paid on <date>" and nothing payable. EXPIRED: "This payment link expired on <date>. Ask <merchant> for a new one." Unknown/invalid id → `notFound()`.

- [ ] **Step 1:** Vitest failing: `qr.test.ts` (version-1 text gives 21×21; a 100-char BR Code is square; `qrPath` of `[[true,false],[false,true]]` equals `"M0 0h1v1h-1zM1 1h1v1h-1z"`), `pay/[id]/actions.test.ts` (invalid id → error without fetch; card fields missing → "Enter the card number."; `MM/YY` parsing "12/35" → `expMonth 12, expYear 2035`; declined API response → decline message; 409 `payment-link-paid` → revalidate, no error).
- [ ] **Step 2–4:** fail → implement → lint, typecheck, test green.
- [ ] **Step 5:** Commit `dashboard: public pay page with Pix QR and card form`.

### Task 5: E2E, screenshots, docs

**Files:**
- Create: `apps/dashboard/e2e/payment-links.spec.ts`
- Modify: `e2e/screenshots.spec.ts` (payment-links list, pay page open/with QR/paid at 390 and 1440, light), `README.md` (feature, endpoints, `payment_link.paid`, `PAYMENTS_LINK_BASE_URL`), `docs/adr/0023-payment-links.md`, `docs/how-it-works.pt-BR.md` (section "Links de pagamento"), `compose.yaml` (`PAYMENTS_LINK_BASE_URL: http://localhost:${DASHBOARD_PORT:-8412}/pay/` on payments), `docs/plans/2026-12-08-p14-vintem-payment-links.md` (copy of this plan).

- [ ] **Step 1:** e2e `an owner creates a link and a buyer pays it from the wallet`: sign in, create link 12,34 "Cesta e2e" expiring in 24 h, copy URL from table, open it in a fresh context (no cookie), click "Show Pix code", QR `img` visible, read the copy-paste field, pay via wallet API (`WALLET_URL` default `http://localhost:8413`, Ana `52998224725` / `vintem-sandbox`, `POST /sessions`, `POST /pix/charge-payments` with `Idempotency-Key`), page shows "Paid" within 10 s without reload; dashboard table shows Paid with a link to the payment. Second test `a buyer pays by card; a declined card is explained`.
- [ ] **Step 2:** Run against compose (`docker compose up -d --build payments dashboard wallet …` per memory notes, Node 22) → green.
- [ ] **Step 3:** Screenshots + §10 inspection; docs; commit `docs: payment links (ADR 0023, README, how-it-works)`.
