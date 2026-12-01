# Case study: Vintém

Vintém is a payments sandbox for Brazilian merchants. It has a double-entry ledger, Pix and card
payments, a merchant API with signed webhooks, a merchant dashboard and a digital account app. No
real money moves through it. This document explains the problem, the decisions that hold the
system together, how they are tested, and what went wrong along the way.

For setup and the API, see the [README](../README.md). The Portuguese study guide
([how-it-works.pt-BR.md](how-it-works.pt-BR.md)) covers the same code in more detail.

## The problem

A payments system can be slow, and it can be missing features, but it cannot get the money wrong. In
practice that means four things:

- **Money moves once.** Clients retry, users double-click and webhooks get redelivered. A retried
  capture must not capture twice.
- **Balances never go negative by accident.** Twenty refunds that each fit the balance on their own
  can still overdraw it if they all run at once.
- **Nothing is lost when a dependency is down.** If the ledger or Kafka is unavailable, the request
  fails clearly, and the work is finished later, still once.
- **Merchants are isolated.** A merchant sees its own payments, keys and webhooks, and nobody
  else's.

Out of scope: real card networks, real Pix settlement and compliance work. The card processor and
the payer's bank are sandbox components inside the system, with their own state machines. The UI
labels them as sandbox.

## What I built

| Part | What it does |
|---|---|
| `services/ledger` | Accounts, journal entries with two or more postings, stored balances, statements |
| `services/payments` | Card (authorize, capture, void, refund) and Pix charges, merchants and API keys, antifraud rules, outbox to Kafka, webhooks |
| `services/wallet` | Account holders, sessions, Pix keys and transfers between holders, statements |
| `libs/pix` | BR Code (Pix copy-and-paste) encoding and parsing |
| `apps/dashboard` | Merchant dashboard in Next.js: payments, refunds, API keys, webhook log |
| `apps/mobile` | Digital account app in Flutter: balance, statement, send and receive Pix |
| `infra/`, `load/` | Tempo, Prometheus and Grafana in compose; a k6 load test |

Java 21 and Spring Boot 3.5 on the backend, Postgres 16, Kafka in KRaft mode. Everything starts with
`docker compose up`. The README has [recorded demos](../README.md#demo) and [architecture diagrams](../README.md#architecture).

## Decisions that carry the system

### 1. Stored balances, locked rows in a fixed order

**Context.** Every balance read could sum the postings, which is always correct and gets slower as
history grows. Or the balance can be stored on the account row and updated with the postings.

**Choice.** The balance lives on the account row. A journal entry locks every account it touches
with `SELECT … FOR UPDATE`, always in id order, checks the non-negative rule, writes the postings
with `balance_after_minor` and updates the balances, all in one transaction. Two transfers in
opposite directions lock A then B in both cases, so they cannot deadlock.

**Rejected.** Optimistic locking with retries. On a busy account most attempts would lose and retry.
With row locks, requests wait in line in the database.

**Consequence.** Reading a balance is a primary-key lookup. Writes to one account are serialized,
and the load test later showed where that limit sits (see below).
[ADR 0002](adr/0002-materialized-balances-and-row-locking.md).

### 2. Idempotency in two layers, with the operation id as the ledger key

**Context.** A capture changes the payment (payments database) and posts to the ledger (ledger
database). One transaction cannot span both.

**Choice.** The payments service records its intent first. Transaction 1 claims the client's
`Idempotency-Key`, locks the payment and inserts an operation as `PENDING`. Then it posts to the
ledger with `Idempotency-Key: payments:{operationId}`. Transaction 2 marks the operation
`SUCCEEDED`, updates the payment, writes the outbox event and stores the response. If the ledger is
down, the client gets `503` with `Retry-After` and the operation stays `PENDING`. A retry with the
same key, or a background resumer after 10 seconds, finishes the same operation. The ledger key is
the operation id, so even if the first call reached the ledger, the money moves once.

The wallet uses the same pattern for Pix transfers, with key `wallet:transfer:{id}`.

**Rejected** (my reasoning; the ADRs record only the chosen design). A distributed transaction
(two-phase commit), which would tie the payments service's availability to the ledger's database.
And calling the ledger without a recorded intent, which loses track of a capture as soon as the
response is lost.

**Consequence.** Two places guard against double effects. The API stores each response and replays
it with `Idempotent-Replayed: true`. The ledger refuses a second entry with the same key.
[ADR 0003](adr/0003-idempotent-journal-entries.md), [ADR 0004](adr/0004-payments-service-and-ledger-operations.md).

### 3. Events through a transactional outbox; webhooks fed from the stream

**Context.** Publishing to Kafka after the commit can lose an event if the process dies in between.
Publishing before the commit can announce a change that then rolls back.

**Choice.** Each state change writes an `outbox_event` row in the same transaction. A relay
publishes the rows in order to Kafka, keyed by payment id. Webhooks are one more Kafka consumer:
they fan out one delivery row per endpoint (unique on endpoint and event, so a redelivered event
becomes one delivery), and a dispatcher sends signed POSTs (Standard Webhooks, HMAC-SHA256) with
exponential backoff from 15 s, up to 8 attempts. Dispatchers claim rows with
`FOR UPDATE SKIP LOCKED` and a 30-second lease, and make the HTTP call outside the transaction.

**Rejected.** Calling the merchant's endpoint inside the payment request. Every payment would then
be as slow and unreliable as the slowest merchant server.

**Consequence.** Delivery is at least once. Receivers deduplicate on `webhook-id`. A merchant
endpoint can be down for hours without slowing a single payment.
[ADR 0005](adr/0005-transactional-outbox.md), [ADR 0007](adr/0007-webhooks.md).

### 4. The dashboard is a backend-for-frontend

**Context.** The merchant signs in with an API key, and that key can refund money.

**Choice.** Next.js server components and server actions make every call to the payments API. The
key sits in an `httpOnly`, `SameSite=Strict` cookie and never reaches the page's JavaScript. Each
payment form carries an idempotency key generated when the page renders, so a double click refunds
once.

**Rejected.** A single-page app calling the API directly. Any script injected into the page could
read the key, and the payments service would need CORS.

**Consequence.** One more server to run. Signing in with an API key is a sandbox shortcut. A
production dashboard would have users and roles. [ADR 0010](adr/0010-merchant-dashboard.md).

### 5. Opaque session tokens and a per-CPF throttle

**Context.** The app needs sessions that can be ended right away, and sign-in must resist password
guessing without revealing who has an account.

**Choice.** `POST /sessions` returns a random token. The database keeps only its SHA-256 hash.
Signing out deletes the session. An unknown CPF and a wrong password get the same `401` and cost the
same BCrypt check. Five wrong passwords in a row lock the CPF for 15 minutes.

**Rejected.** JWTs. Ending a session early would need a revocation list, which is a session table by
another name.

**Consequence.** Anyone who knows a CPF can lock its holder out for 15 minutes. The ADR records that
trade-off and what production would do instead.
[ADR 0011](adr/0011-wallet-service-and-holder-sessions.md).

## How I know it works

The tests run against real Postgres and Kafka (Testcontainers). The payments and wallet tests start
the real ledger in the same JVM instead of mocking it, so a contract mismatch fails the build.

| Claim | Test | What it does |
|---|---|---|
| No overdraft under concurrency | `ConcurrencyTest.parallelDebitsNeverOverdraw` | 20 parallel debits of 10 against a balance of 100: exactly 10 succeed |
| No deadlock | `ConcurrencyTest.crossTransfersDoNotDeadlock` | Opposite transfers between two accounts at the same time |
| One key, one entry | `ConcurrencyTest.sameKeyInParallelPostsOnce` | The same idempotency key from 10 threads |
| The ledger balances | `LedgerInvariantTest` | After the suite: debits equal credits per currency, every stored balance equals the replay of its postings |
| Refunds cannot exceed the capture | `PaymentConcurrencyTest.parallelRefundsNeverExceedTheCapturedAmount` | 10 parallel refunds of 30 against a capture of 100: exactly 3 succeed |
| One capture, one entry | `PaymentConcurrencyTest.parallelCapturesPostOneLedgerEntry` | 10 parallel captures |
| Ledger outage | `LedgerOutageTest` | Ledger down mid-capture: `503`, then the retry or the resumer posts exactly one entry; pending refunds reserve their amount |
| Kafka outage | `kafkaOutageKeepsEventsQueuedInOrder` | Kafka refuses events: the relay stops at the first failure, so later events cannot overtake it, and all of them go out once Kafka is back |
| Tenant isolation | `TenantIsolationTest` | Another merchant's payment is `404`; the same idempotency key used by two merchants creates two payments |
| Webhooks sent once | `twoDispatchersNeverSendTheSameDeliveryTwice` | Two dispatchers race over 10 deliveries |
| Wallet overdraft | `TransferConcurrencyTest.parallelTransfersNeverOverdrawTheWallet` | 10 parallel Pix of R$ 200 from R$ 1.000: exactly 5 complete, balance 0 |
| One trace across async hops | `aCaptureIsOneTraceFromTheRequestToTheLedger`, `OutboxTracingTest` | Request, ledger, outbox, Kafka and webhook consumer share one trace |

Taking `FOR UPDATE` out of `AccountRepository.lockAll` breaks the first test. That is the check
that the test really exercises the lock.

The dashboard has Vitest unit tests and a Playwright suite against the running stack (double-submit
refund, key shown once, revoked key mid-session). The Flutter app has widget tests and an
end-to-end suite that drives its web build.

## What the load test found

k6 runs a merchant's mix against payments: card authorize and capture, Pix charge and payment,
lists, and same-key retries. All of it runs in Docker on one Apple M3 Pro laptop, with k6 on the
same machine ([method and raw results](load-test.md)).

| Iterations/s | Requests/s | p50 | p95 | p99 | Failed |
|---:|---:|---:|---:|---:|---:|
| 50 | 86 | 3.1 ms | 8.8 ms | 14.4 ms | 0 % |
| 300 | 498 | 2.3 ms | 9.1 ms | 68.5 ms | 0 % |
| 600 | 995 | 2.7 ms | 29.0 ms | 163.9 ms | 0 % |
| 1000 | 1,146 | 94.2 ms | 559.3 ms | 756.8 ms | 0 % |

The 1000 step failed the p95 threshold of 250 ms and dropped 21,542 iterations. Part of that drop is
k6 itself, which hit its limit of 300 virtual users.

It found two defects:

1. **The outbox relay topped out at about 200 events/s,** one batch of 100 every 500 ms. From 300
   iterations/s up the API stayed fast, but the queue reached 84 thousand events and webhooks fell
   almost 4 minutes behind. Only the outbox metric showed it. Fix: keep publishing while batches
   come back full.
2. **Every capture scanned the whole idempotency table.** A lookup by `operation_id` had no index.
   Postgres reached 700 % CPU, and throughput fell on each run as the table grew. A bigger
   connection pool made it worse, because more scans ran at once. `pg_stat_user_tables` showed the
   sequential scans. Fix: a partial index, plus a test that runs `EXPLAIN` with
   `enable_seqscan = off` and fails if the lookup does not use an index.

The limit that remains is the design from decision 1. Near 600 iterations/s, every capture credits
the same merchant wallet and debits the same clearing account, so transactions queue on those row
locks: CPU around 65 %, a full connection pool, connections waiting on `Lock: tuple`. This is the hot-account problem. The known
ways out are splitting the clearing account into several or posting in batches. I did not build
either, because a sandbox with one test merchant does not need them.

## What review caught

Each pull request got an independent AI review. Some findings came after the feature had merged and
were fixed in a follow-up pull request. These are the ones that mattered:

- **Sign-in lockout bypass (security).** The throttle locked the CPF's row with
  `SELECT … FOR UPDATE`, but a CPF with no recent failures had no row, so nothing was locked. A
  burst of concurrent wrong passwords on a fresh CPF got 25 × `401` (25 real BCrypt checks) against a
  limit of 5, and a
  successful sign-in deleted the row, which reopened the gap. Fix: insert an empty row
  (`ON CONFLICT DO NOTHING`) before locking it, and reset the counter to zero instead of deleting
  the row. A second fix moved the dummy BCrypt check of a locked attempt out of the transaction,
  because it held a pool connection while it ran. Tests:
  `SignInThrottleConcurrencyTest`, `LockedSignInTest`.
- **Idempotency fingerprint too weak.** The request hash for a card payment saw only the last four
  digits, expiry and holder name. The same key sent with a different card that shared those
  replayed the first payment. Fix: include the keyed card fingerprint. Test:
  `sameKeyWithAnotherCardSharingLast4IsAConflict` (`409`).
- **Webhook order within a batch.** Claimed deliveries came back in arbitrary order, so a receiver
  could get `payment.captured` before `payment.authorized`. Fix: send each claimed batch oldest first. ADR 0007 now
  says ordering holds per batch, not globally. Test: `aBatchIsSentOldestFirst`.
- **500 instead of 401.** If an API key row disappeared between authentication and the query, the
  request failed with a `NoSuchElementException`. Test: `keyRowGoneAfterAuthenticationIs401`.
- **Grafana open to the network.** Compose published Grafana, which grants anonymous visitors admin
  rights, on every interface. Grafana and Prometheus now bind to `127.0.0.1`, and ADR 0012 later
  applied the same rule to every service port. This was a compose change, checked by hand with
  `docker compose ps`; there is no test for it.

The first finding is the one I would bring up in an interview. A `SELECT … FOR UPDATE` that matches
no row locks nothing. The code read correctly, and only concurrent requests on a fresh CPF showed the problem. The
reviewer reasoned it out and confirmed it with a live burst; the test came after, and failed before
the fix.

## Limits and next steps

- **Hot accounts.** See the load test. Sharding the clearing account is the first step if one
  merchant ever needs more throughput.
- **SSRF on webhooks.** The sandbox accepts private addresses on purpose, because the demo receiver
  runs on the developer's machine. Production would resolve DNS at send time and refuse private
  ranges ([ADR 0007](adr/0007-webhooks.md)).
- **Velocity rule race.** Two simultaneous attempts can both see the count one below the limit.
  That is acceptable for a score. A hard limit would need a lock
  ([ADR 0008](adr/0008-antifraud-rules.md)).
- **Dashboard sign-in by API key** and the **app session kept in memory** are sandbox shortcuts.
  Production would have users with roles, and refresh tokens in each platform's secure storage.
- **Lockout as denial of service.** Anyone who knows a CPF can lock its holder out
  ([ADR 0011](adr/0011-wallet-service-and-holder-sessions.md)).

## How this was built

The code was written by AI (Claude Code) working from plans, under my direction and review. Each
feature has its plan in [`docs/plans/`](plans/), and its pull request lists the decisions and how
to review them. An independent AI review read each pull request. Findings it raised before merge
were fixed on the branch; findings that came later went into follow-up pull requests, listed above.

---

Built with AI under the direction and review of Heitor Schleder.
