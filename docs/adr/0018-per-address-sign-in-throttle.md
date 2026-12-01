# 0018 — Sign-in attempts limited per client address, through a vendored comporta

- Status: accepted
- Date: 2026-12-01

## Context and problem

The wallet locks a CPF after five wrong passwords in a row (ADR 0011, P6F). That stops guessing one
holder's password. It does not stop password spraying: one address tries a common password once on
each of many CPFs, so no CPF ever reaches five failures. Nothing limited attempts per caller.

The limit has to hold across wallet instances, so it cannot live in one JVM's memory. `comporta`, the
portfolio's Redis rate limiter, already does this atomically with Redis's clock, but it is not
published to any registry.

## Considered options

1. A per-address counter table in Postgres, next to `sign_in_throttle`.
2. comporta's Spring starter: a filter rule on `POST /sessions`.
3. comporta's core, called from `SessionService` before the credential check.

## Decision

Option 3.

- **Vendored as source.** `libs/comporta` is a copy of comporta's `core/src/main` at commit `773184c`,
  with a build file and no local changes (see `libs/comporta/VENDORED.md`), like the outbox starter in
  ADR 0015.
- **Core, not the starter.** The starter's filter answers with `about:blank` problems. The wallet's
  clients read `https://vintem.dev/problems/too-many-attempts`, and the Flutter app already shows a
  message with the wait for that type. Calling the limiter from code keeps one problem type for both
  limits; the `detail` says which one ("from this address" or "failed sign-ins").
- **Every attempt counts, successful ones too.** Each `POST /sessions` takes one permit from a sliding
  window of 20 per 15 minutes per address (`vintem.wallet.address-throttle.*`) before Postgres or
  BCrypt are touched. Counting only failures would mean checking the password first, and an address
  over its budget would still learn that a guess was right. comporta has no way to read a budget
  without taking a permit, so the check-then-count alternative would also let a parallel burst through.
  Twenty attempts in 15 minutes leaves room for a holder who signs in, out and in again.
- **The address is the TCP peer** (`getRemoteAddr()`). `X-Forwarded-For` is never read, because any
  client can send it. Behind a proxy, `server.forward-headers-strategy` is the switch, and only when
  the proxy overwrites the header.
- **Redis down → the attempt goes through.** comporta's fail-fast client waits at most 200 ms, then the
  limiter's `ALLOW` policy decides. The per-CPF lockout lives in Postgres and keeps working, and sign-in
  does not go down with Redis. `wallet_sign_in_address_throttle_total{outcome="degraded"}` counts these,
  and comporta logs one warning every 10 s.
- **The connection opens at startup.** comporta connects on first use, and while one thread connects,
  every other caller is let through. A burst of sign-ins right after a start would have skipped the
  limit (the review reproduced 20 × 401 with a budget of 3), so `RateLimiterWarmUp` takes one permit on
  an unused key when the application is ready.
- **Redis in compose is memory-only** (`--save ""`) and unpublished. Losing the budgets on a restart
  resets at most one 15-minute window.

Option 1 adds a write per attempt to the database the throttle protects, and a table that needs its own
retention. Option 2 was the least code, but changes the error clients see.

## Consequences

- One more container in compose. The wallet waits for it to be healthy but starts without it too.
- Many holders behind one NAT share a budget. A busy office would need a higher limit or a key other
  than the address.
- While Redis is unreachable, spraying is limited only by BCrypt's cost per attempt. The same holds for
  the moment the limiter reconnects after an outage: callers that arrive while it connects, and for one
  second after a failed attempt, go through. Making them wait for the connection belongs in comporta.
- Tests run a Redis container next to Postgres. `AddressThrottleApiTest` covers the budget across
  CPFs, the right password refused once over budget, 20 parallel attempts with a budget of 3, and a
  paused Redis.
