# 0019 - The wallet pays merchants' Pix charges through payments

- Status: proposed
- Date: 2026-12-07

## Context and problem

A Balaio buyer gets a Pix charge from payments at checkout (a dynamic BR Code with payments' sandbox
receiver key and the charge's txid). Until now only `POST /sandbox/pix/{txid}/pay`, which plays the
payer's bank, could pay it: reading the code in the wallet answered `404 pix-key-not-found`, because
the key belongs to no wallet holder (ADR 0011). A buyer with a Vintém wallet could not pay an order
with the Vintém app.

Paying a charge touches both services. The wallet knows the holder, their session, their wallet
account and their Idempotency-Key; payments owns the charge, its state machine, the merchant's
account and the events that make webhooks fire. The money has to move once, in one journal entry,
whatever retries, outages and concurrent payers do.

## Considered options

- **The wallet posts the entry, then tells payments the charge is paid.** Two writes in two
  services with nothing tying them: a crash between them leaves money moved for a charge still
  `PENDING`, and two holders paying the same charge are only stopped after both were debited.
- **Payments pulls the money from the wallet service.** Payments would need the wallet's sessions
  or a second API in the wallet, for the same result.
- **The settlement operation gets a payer.** Payments' `PIX_SETTLEMENT` operation (ADR 0004) can
  carry a payer ledger account and a payer reference. With a payer, the entry debits that wallet
  instead of the Pix clearing account. Chosen.

## Decision

**Payments.** `payment_operation` gains `payer_account_id`, `payer_reference` and
`ledger_entry_id`. A small service-to-service API, the wallet rail, is added:

- `GET /wallet-rail/pix/charges/{txid}`: the merchant's name, amount, status and expiry.
- `POST /wallet-rail/pix/charges/{txid}/payments` with `payerAccountId` and `payerReference`.

The pay call locks the payment row like the sandbox bank does, then decides: a pending or succeeded
settlement with the same reference is resumed or replayed; another payer's pending settlement is
`409 charge-payment-in-progress`; a charge already paid by someone else is
`409 charge-already-paid`; an expired charge is `422 pix-charge-expired`. Otherwise it reserves a
`PIX_SETTLEMENT` with the payer and hands it to the same `OperationCompleter` as every other money
movement: one journal entry (DEBIT payer wallet, CREDIT merchant, key `payments:<operationId>`), the
charge becomes `PAID`, `payment.captured` is queued, and webhooks fire as for any Pix. An insufficient
balance fails the settlement and leaves the charge payable by someone else. If the caller's own
settlement is being posted by another caller (payments' resumer), the answer is
`503 settlement-pending`, not a conflict: the money may still move, so the wallet must retry rather
than give up. The sandbox bank gets `409 charge-payment-in-progress` while a wallet is paying.

The rail is guarded by a shared token (`PAYMENTS_WALLET_RAIL_TOKEN`, header `X-Wallet-Rail-Token`,
constant-time compare); with no token configured it does not exist (`404`), like the operator API.
Network position alone is not enough: payments is the merchant-facing service, and anyone who could
call the rail could debit any wallet. The rail is hidden from the OpenAPI document because it is not
part of the merchant API, so the committed `docs/openapi/payments.json` and the SDKs do not change.

**Wallet.** A code whose key is payments' receiver key (`vintem.wallet.payments.pix-key`) is a
charge. `POST /pix/codes/read` answers `kind: CHARGE` with the merchant, amount and status from
payments, never from the pasted text. `POST /pix/charge-payments` takes the code under the holder's
`Idempotency-Key` and follows ADR 0011's transfer steps with payments in place of the ledger: reserve
a `pix_charge_payment` row, take a 30-second lease, call the rail with the reference
`wallet:charge-payment:<id>`, mark it `COMPLETED` with the entry id payments returns. A business
refusal fails the row and releases the key; payments being unreachable (or `settlement-pending`)
leaves it `PENDING` with `503 payments-unavailable`, and the same key or
`PendingChargePaymentResumer` finishes it. Because payments keys the settlement by the reference, a
lost response is replayed there, never paid twice. The statement names the merchant on those lines
(`CHARGE_PAID`, "Pix payment").

## Consequences

- A holder can pay a Balaio order from the app, and every effect of a paid Pix (webhooks, the
  order's confirmation, the invoice) follows from the one path payments already had.
- Two holders paying one charge take turns on payments' row lock: one is debited, the other gets
  `409`. Covered by `WalletRailConcurrencyTest` with real payments and ledger.
- The wallet's tests play the rail with a stub that posts real ledger entries; payments' own tests
  prove the rail. The contract between the two is checked by running the compose stack.
- One sandbox receiver key and one name are written into every charge code. The wallet shows the
  merchant's real name from payments, so the name in the code does not matter. A production rail
  would carry the merchant's own key and name in the code.
- Refunding a charge paid from a wallet still credits the Pix clearing account, as for the sandbox
  bank. Crediting the payer's wallet back is the next item (E2); `payer_account_id` on the
  settlement is what it will read.
