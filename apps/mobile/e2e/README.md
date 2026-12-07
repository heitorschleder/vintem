# Wallet app end-to-end tests

Playwright drives the Flutter web build of the app against the real wallet service from compose:
Ana signs in, sends R$ 12,34 to `bruno.souza@example.com`, her balance drops by exactly 1234 and
her statement starts with "Pix sent · Bruno Souza"; Bruno signs in and sees "Pix received" and
his balance up by 1234. A second test creates a Pix code on the receive screen (QR and
copy-and-paste text), copies it, and pastes it into Send, which reads it back with the amount
locked. A third covers the states the stack cannot produce on demand by answering single
requests with `page.route`: statement down, a statement with no movements, a `503` on a transfer
(the retry goes to the real wallet with the same `Idempotency-Key`, after Back asks before
leaving the unconfirmed transfer), a transfer still processing on home, and an expired session.
A fourth creates a Pix charge as the sample merchant (payments API, as Balaio's checkout does),
pastes its code as Ana, pays "Padaria Central (sample)" and checks the receipt, the statement line,
her balance and the charge `PAID`; the same code again shows the charge as already paid.

Assertions compare balances before and after, so the suite runs on a fresh or a used database and
can run again. The failed sign-in uses a new CPF that no holder owns on every run, so repeated runs
lock out neither Ana nor Bruno nor the test's own CPF. Each test runs at 390 px (phone) and 1440 px (desktop browser), one at a time.

## Run

Requires Docker, fvm, Node 20 and Python 3 (serves the build).

```bash
# repo root: wallet, ledger and Postgres with the sample holders
docker compose up --build -d --wait wallet payments

# apps/mobile: build for the wallet URL the browser will use
fvm flutter build web --pwa-strategy=none --dart-define=WALLET_URL=http://localhost:8413

# apps/mobile/e2e
npm ci
npx playwright install chromium
npm test
```

`npm test` serves `../build/web` on `http://127.0.0.1:5555` and refuses to start when the build
points at another wallet URL.

| Variable | Default | |
|---|---|---|
| `WALLET_URL` | `http://localhost:8413` | Wallet as the browser reaches it. Build with the same value. |
| `APP_PORT` | `5555` | Port the build is served on. |
| `PAYMENTS_URL` | `http://localhost:8411` | Payments API, where the merchant charge is created. |

Next to a stack that already holds the default ports, use another compose project and port:

```bash
WALLET_PORT=18413 docker compose -p vintem-e2e up --build -d --wait wallet
fvm flutter build web --pwa-strategy=none --dart-define=WALLET_URL=http://localhost:18413
WALLET_URL=http://localhost:18413 APP_PORT=5556 npm test
docker compose -p vintem-e2e down -v
```

The wallet allows browser origins on any `localhost` / `127.0.0.1` port by default
(`WALLET_CORS_ORIGINS` in compose).

## Screenshots

Every screen is saved to `screenshots/<screen>-<width>.png` (not committed): sign in (empty,
validation, wrong credentials, session ended), home (with movements, recipient, empty, load
error, processing), send (empty, unknown key), confirm (key, from a code, not enough balance,
unconfirmed after a `503`, leave dialog), receipt, and receive (keys, with a code). They are for reviewing layout at both
widths against the rules in `CLAUDE.md`.

## Demo recording

`npm run demo` records the GIF in the main README (`docs/images/demo-wallet.gif`): Ana signs in,
sends R$ 12,34 to Bruno by email key, sees the receipt, her statement and her keys. It uses the
same build and stack as the tests, plays at 390 px and needs ffmpeg (`scripts/demo-gif.sh` does
the conversion). It moves R$ 12,34 from Ana to Bruno on each run, like the tests.
