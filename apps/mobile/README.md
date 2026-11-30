# Vintém Wallet (Flutter)

Digital account app for the Vintém sandbox, backed by `services/wallet`: sign in as a sample
holder, see the balance and statement, send Pix by key or copy-and-paste code, and receive with
your keys or a code (QR and copy-and-paste text). Every screen shows the "Sandbox" label; no real
money moves.

Flutter 3.50.1, pinned in `.fvmrc` (use [fvm](https://fvm.app) or a matching `flutter`). The iOS
build targets iOS 15 or later and builds for the simulator with Xcode 27:
`fvm flutter build ios --simulator --debug`. Widgets come from the `material_ui` and
`cupertino_ui` packages, which replace the deprecated `package:flutter/material.dart` and
`package:flutter/cupertino.dart` libraries since Flutter 3.47.

## Run

Start the wallet from the repo root (`docker compose up --build`, or only what the app needs:
`docker compose up --build -d --wait wallet`), then:

```bash
fvm flutter pub get
fvm flutter run -d chrome                     # wallet on http://localhost:8413
fvm flutter run -d <ios-simulator>            # same URL
fvm flutter run -d <android-emulator> --dart-define=WALLET_URL=http://10.0.2.2:8413
```

`WALLET_URL` is read at build time (default `http://localhost:8413`); set it when the wallet runs
on another host or port (`WALLET_PORT` in compose). Compose publishes the wallet on `127.0.0.1`
only, so a simulator, an Android emulator or a browser on the same Mac reaches it, but a physical
phone on your network does not; to try the app on a phone, change the wallet's binding in
`compose.yaml` on your machine (see ADR 0012 in `docs/adr`). The session token is kept in memory only, so
the app asks you to sign in again after a restart.

Sample holders (password `vintem-sandbox`): Ana Lima, CPF `52998224725`, starts with
R$ 1.500,00; Bruno Souza, CPF `11144477735`, starts with R$ 0,00.

## Tests

```bash
fvm flutter analyze
fvm flutter test
```

Widget tests run the screens against a fake `WalletGateway`: loading, empty and error states,
double taps, the retry after a `503` with the same idempotency key, asking before leaving an
unconfirmed transfer, transfers still processing on home, and layout at 390 px and
1440 px. End-to-end tests against the real wallet are in [`e2e/`](e2e/README.md).

## Layout

- `lib/api/` HTTP client (`WalletApi`), models, RFC 9457 problems
- `lib/session.dart` in-memory session; any `401` ends it and returns to sign in
- `lib/screens/` sign in, home, send, confirm, receipt, receive
- `lib/widgets/` app bar, panels, notices, statement rows, Sandbox label
- `lib/theme.dart` design tokens, mirrored from the merchant dashboard
