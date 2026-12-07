# 0020 - A refund of a wallet-paid charge goes back to that wallet

- Status: proposed
- Date: 2026-12-07

## Context and problem

Since ADR 0019 a holder can pay a merchant's Pix charge from the Vintém wallet. The settlement
debits the holder's wallet, but a refund still did what it does for a charge paid by the sandbox
bank: it debited the merchant and credited the Pix clearing account. The merchant lost the money and
the holder never got it back.

## Considered options

- **Look the payer up when the refund is posted.** `OperationCompleter` would read the payment's
  settlement each time it posts a refund. The refund row would not say where its money went, and
  the answer would depend on reading another row at post time, including from the resumer.
- **Store the payer on the refund when it is reserved.** The refund is reserved with the payment
  row locked; at that moment the succeeded settlement is known, and its `payer_account_id` is copied
  onto the `REFUND` operation. Chosen.

For the holder's statement:

- **The wallet asks payments which entries are refunds.** A new rail endpoint, a call on every
  statement page, and a statement that degrades when payments is down.
- **Payments describes the entry for the holder.** The ledger entry's description is
  `Refund from <merchant>`, and the wallet already shows entries it does not know as lines titled by
  their description. Chosen.

## Decision

`PaymentService.refund` reads the succeeded `PIX_SETTLEMENT` under the payment lock and, when it has
a payer, inserts the `REFUND` with that `payer_account_id` and no `payer_reference`. The reference
names one payment attempt, and the wallet rail resumes or replays settlements by it; leaving it off
refunds keeps a rail retry from ever picking up a refund. A check constraint (V12) holds the rule: a
settlement has both fields or neither, a refund may have only the account, other operations have
neither.

`OperationCompleter` already posts with the payer's account as the non-merchant side, so the entry
is DEBIT merchant, CREDIT the holder's wallet, under the same key (`payments:<operationId>`), status
change, `payment.refunded` event and webhooks as any refund. Partial refunds each credit the wallet;
the sum is limited by the captured amount as before. A merchant short of balance gets
`422 insufficient-balance` with the merchant's message: only a settlement debits the payer.

Card payments and Pix charges paid by the sandbox bank have no payer and keep crediting the clearing
accounts.

## Consequences

- The holder's balance is restored by the same entry that moves the money out of the merchant's
  wallet, and their statement shows an incoming line "Refund from Padaria Central (sample)".
- The statement line is `kind: OTHER`; the wallet does not know it is a refund. If the app ever needs
  a refund icon, the rail can expose the refund entries then.
- The merchant's name is written into the entry when it is posted. A later rename does not change
  old statement lines, as with a bank statement.
- The wallet rail answers a paid charge before it looks at pending operations, so a wallet retrying
  its payment while a refund is still pending gets its settlement back, not
  `409 charge-payment-in-progress` (which would make the wallet mark a debited payment FAILED).
- The entry's description is now a contract between payments and the wallet's statement; the
  wallet's tests copy it in `StubPayments.refund`.
- Refunds made before V12 of wallet-paid charges credited Pix clearing and stay as they are.
