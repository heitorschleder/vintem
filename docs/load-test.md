# Load test

How fast the payments API goes on one laptop, what limits it, and two defects the test found.
These numbers come from runs on 2026-11-29. They describe this machine, not a production sizing.

## Setup

- **Machine:** Apple M3 Pro, 11 cores, 18 GB. Docker Desktop VM with 11 CPUs and 7.75 GB.
- **Stack:** the default `compose.yaml`, so Postgres, Kafka, ledger, payments, Tempo, Prometheus
  and Grafana all run on that VM, with tracing on and every request sampled. k6 runs in a container
  on the same VM, so it takes CPU from the system it measures.
- **Data:** each series starts on a fresh database (`docker compose down -v`). Each step adds its
  payments to the ones before it.
- **Script:** [`load/payments.js`](../load/payments.js). One merchant (the seeded sample key).
  Arrival rate is fixed, so a slow server gets the same traffic and k6 counts what it could not
  start (`dropped`). Each iteration does one of these:

  | Share | Iteration | Requests |
  |---|---|---|
  | 60 % | Card authorize, then capture | 2 |
  | 25 % | Pix charge, then the sandbox payer pays it | 2 |
  | 10 % | List the latest 20 payments | 1 |
  | 5 % | Card authorize sent twice with the same `Idempotency-Key`; the second must replay the first | 2 |

  Card numbers are random and Luhn-valid, and amounts run from R$ 1,00 to R$ 300,00, so the
  processor approves every card and no risk rule fires. This measures the main path, not the
  decline paths.
- **Thresholds:** fewer than 1 % failed requests, p95 under 250 ms, more than 99 % of checks
  passing, and 100 % of replays correct.

```bash
docker compose up --build -d
docker compose --profile load run --rm k6                       # 50 iterations/s for 2 min after a 30 s ramp
RATE=300 DURATION=1m RAMP=20s docker compose --profile load run --rm k6
```

k6 writes its summary to `load/results/summary.json`. The runs below are kept as
`load/results/2026-11-29-rate-<rate>.json`.

## Results

| Target (iterations/s) | Requests/s | Requests | Median | p95 | p99 | Max | Failed | Dropped iterations | Thresholds |
|---:|---:|---:|---:|---:|---:|---:|---:|---:|---|
| 50 | 86 | 12,828 | 3.1 ms | 8.8 ms | 14.4 ms | 206 ms | 0 | 0 | pass |
| 150 | 250 | 19,966 | 2.2 ms | 6.4 ms | 12.4 ms | 56 ms | 0 | 0 | pass |
| 300 | 498 | 39,865 | 2.3 ms | 9.1 ms | 68.5 ms | 368 ms | 0 | 12 | pass |
| 600 | 995 | 79,620 | 2.7 ms | 29.0 ms | 163.9 ms | 874 ms | 0 | 129 | pass |
| 1000 | 1,146 | 92,131 | 94.2 ms | 559.3 ms | 756.8 ms | 1,611 ms | 0 | 21,542 | p95 fails |

Requests/s is averaged over the whole run, ramp included. At every step, all
checks passed and every retried request came back as a replay of the first payment.

At 1000 iterations/s k6 also reached its own limit of 300 virtual users (`maxVUs` in the script):
with requests taking about 200 ms, 300 users cannot start 1000 iterations per second. Part of the
dropped iterations at that step is the client, not the server. The server limit below shows up
first anyway, as latency rising from 29 ms to 559 ms at p95.

After the five steps, one more 1000 iterations/s run (40 s after a 10 s ramp) ran while Postgres
lock waits were sampled for the next section. Its summary is
`load/results/2026-11-29-rate-1000-lock-check.json`: 53,072 requests, median 99.5 ms, p95 609 ms,
p99 1,222 ms, no failures, 17,079 dropped iterations. It is close to the 1000 step and adds its
payments to the totals in the money check.

**Where it stops:** at about 600 iterations/s (roughly 1,000 requests/s). Past that, the ledger's
connection pool fills up (10 in use, up to 186 waiting) while CPU sits around 65 %. During the lock-check
run, Postgres showed 9 of the 10 ledger connections waiting on row locks (`Lock: tuple` and `Lock: transactionid`).
Every capture and every Pix settlement in this test credits the same merchant wallet and debits the
same sandbox clearing account. The ledger locks the account rows it changes (ADR 0002), so those
postings wait on each other one at a time. More connections or more CPU would not help. Real traffic
is spread across many merchants, but a large merchant or a single clearing account hits the same
wall. The usual fixes are splitting the clearing account into several sub-accounts, or posting to
hot accounts in batches. Both change the ledger's design, so they are left for a later decision.

**The money adds up.** After all six runs, the sample merchant's wallet in the ledger held
R$ 20.037.691,74, exactly the sum of captured card payments and paid Pix charges in the payments
database (94,052 captures and 39,128 Pix payments). Debits equal credits over all 266,362 postings,
and all 133,180 operations ended `SUCCEEDED`. The 7,760 authorized payments that were never
captured are the first half of the retry iterations, which authorize but do not capture.

## What the test found

The first series, run before the two fixes below, broke down much earlier. Both problems were
invisible in the functional tests.

### 1. The outbox relay published at most about 200 events/s

The relay sent one batch of 100 events per 500 ms tick. From 300 iterations/s up, payments created
events faster than that. The API stayed fast, but the *Outbox backlog* panel climbed to 84,737
events, and the *Oldest unpublished event* panel reached 221 s. Merchants would have received
webhooks almost four minutes late, and the API's latency would have shown nothing wrong.

Fix: the relay keeps publishing while batches come back full, as the webhook dispatcher already
does (`OutboxRelayDrainTest`). Events stay in order and are still delivered at least once. After
the fix, the backlog never passed 683 events and the oldest event never waited more than 0.7 s.
The relay published up to 1,270 events/s.

### 2. Each capture scanned the whole idempotency table

At 600 iterations/s, throughput reached about 350 iterations/s and then got worse with every run on
the same database: 348, then 248, then 202. Postgres was using 712 % CPU, against 119 % for the
payments service. `pg_stat_user_tables` showed 87,274 sequential scans of `idempotency_record`,
reading 6.7 billion rows: one full scan per capture, refund and Pix settlement. Finishing an
operation looks its idempotency record up by `operation_id`, and that column had no index.

A larger connection pool did not help. With 20 connections instead of 10, throughput fell to 248
iterations/s, because more queries ran the same scans at once.

Fix: migration `V7` adds a partial index on `operation_id`. `QueryPlanTest` fails if either lookup
plans a sequential scan. After the fix, the same step passes with a p95 of 29 ms and Postgres at
about 160 % CPU.

## Reading the dashboard during a run

Open Grafana at <http://localhost:3410> (the *Vintém payments* dashboard is the home page) while
k6 runs:

- *Requests per second by route* and *Latency by route, p95* show the load arriving. The dots on
  the latency panels are exemplars: click one to open that request's trace in Tempo.
- *Outbox backlog* and *Oldest unpublished event* should go back to zero between iterations. A line
  that keeps climbing means webhooks are falling behind.
- *Ledger calls from payments* is measured by the payments client; *Ledger server time* is
  measured by the ledger. A gap between them is time outside the ledger's request handling: network, new connections, or
  requests queued for a ledger worker thread.
- *Database connections* shows "ledger waiting" rising first when the ledger's hot-account locks
  become the limit.

![Vintém payments dashboard after the load steps](images/grafana-payments-dashboard.png)

A capture traced through every hop: the payments request, the ledger posting, then (after the
relay's next poll) the outbox publish, the Kafka send and the webhook consumer:

![A capture trace in Tempo](images/tempo-capture-trace.png)
