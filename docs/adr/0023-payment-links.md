# 0023 - Payment links: one payment per link, paid by Pix or card

- Status: proposed
- Date: 2026-12-08

## Context and problem

A merchant without a checkout (a shop on a chat app, a class, an invoice) wants to send a buyer a URL
and get paid once. The buyer picks Pix or card on a public page; the merchant sees the link as paid and
gets a webhook. Two buyers, or one buyer on two devices, may try to pay at the same time with different
methods, and the money must move once.

## Considered options

1. A link creates one Pix charge and one card payment up front. Card payments are created per attempt
   (declines are normal), so this does not fit, and an unused Pix charge would sit in every list.
2. A link is a reusable product page (many payments). The item asks for "paid links show as paid": a
   link here is a request for one payment.
3. A `payment_link` row with OPEN or PAID status. Payments made for it carry `payment.payment_link_id`.
   The link turns PAID where captures and settlements are applied. Chosen.

## Decision

- **Model.** `payment_link(id, merchant_id, amount_minor, currency, description, expires_at, status,
  payment_id, paid_at, created_at)`. Only OPEN and PAID are stored; an OPEN link read after
  `expires_at` is EXPIRED, like an expired Pix charge. `expires_at` is optional and at most a year ahead.
  Creating a link moves no money and takes no Idempotency-Key, like webhook endpoints.
- **Merchant API.** `POST /payment-links`, `GET /payment-links` (cursor pagination), `GET
  /payment-links/{id}`. The response's `url` is `PAYMENTS_LINK_BASE_URL` + id, the dashboard's
  `/pay/<id>` page.
- **Buyer API.** `/public/payment-links/{id}` (read), `/pix` and `/card` need no credential. The id is
  a random UUID; the answers show the merchant's name and nothing else about it (no ids, risk data or
  other links). The dashboard's `/pay/[id]` page calls them from its server.
- **Buyer keys.** The card endpoint's Idempotency-Key comes from the buyer, so it is stored as
  `link:<link id>:<key>`: a buyer can neither take nor probe a key the merchant uses on its own API.
- **Processing.** The public view carries `processing` while a payment of an OPEN link is being posted
  (ledger slow or down). The pay page then hides both forms, says the payment is being confirmed and
  keeps refreshing until the link is PAID.
- **Pix.** A link owns at most one payable Pix charge. `POST .../pix` returns it, or creates one that
  expires with the link or in 30 minutes, whichever is first. The charge is an ordinary Pix charge, so
  the sandbox bank and the Vintém wallet (ADR 0019) pay it unchanged.
- **Card.** `POST .../card` (Idempotency-Key required) authorizes the card with the usual risk rules and,
  in the same transaction, reserves the capture of the full amount. Then the capture is posted like any
  other. A decline leaves the link OPEN; the next attempt is a new key. If the ledger is down the answer
  is `202` with the payment AUTHORIZED, and the pending-operation resumer finishes it.
- **One payment per link.** Both buyer paths lock the link row first. The card path then locks the
  link's unpaid Pix charges, refuses while any payment of the link has a PENDING operation
  (`payment-link-payment-in-progress`), and, once the card is approved, ends those charges' validity
  (`pix_expires_at = now`), so a bank or wallet trying to settle one gets `pix-charge-expired`. A wallet
  that reserved a settlement first holds the charge's row lock, so the card path waits for it and then
  finds the settlement pending.
- **Lock order.** Link row, then payment rows, everywhere: `OperationCompleter.apply` locks the payment's
  link before the payment. Without that, a card payment (link → Pix charge) and a settlement being
  applied (Pix charge → link) could deadlock.
- **Paid.** `OperationCompleter.apply` is where every capture and settlement lands (card path, sandbox
  bank, wallet rail, resumer). For a payment with a link it sets the link PAID with that payment in the
  same transaction and queues `payment_link.paid` through the outbox: the usual envelope (`id`, `type`,
  `occurredAt`, `payment`) plus `paymentLink`, the link as the merchant API shows it.

## Consequences

- Webhook receivers get `payment.captured` and then `payment_link.paid` for the same payment. Receivers
  that only know payment events ignore the new type (the SDKs keep `type` a plain string).
- A merchant who captures an old authorization of an already paid link by hand gets a second payment
  for it; the link stays paid by the first one and a warning is logged. The merchant refunds one.
- A link cannot be cancelled before it expires. That is an endpoint and a status away when needed.
- The public endpoints are open to anyone holding a link id. A buyer can create at most one live Pix
  charge per link, and card attempts go through the risk rules (velocity, repeated declines).
