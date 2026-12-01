"use client";

import { Icon, Notice, SubmitButton } from "@heitorschleder/trama";
import { Ban, Check, Undo2 } from "lucide-react";
import { useActionState, useState } from "react";
import { IDLE, type ActionResult } from "@/lib/action-result";
import { formatMinor } from "@heitorschleder/trama";
import type { PaymentAction } from "@/lib/payments";
import { capturePayment, refundPayment, voidPayment } from "./actions";
import styles from "./actions.module.css";

/** One idempotency key per form, minted by the server when the page renders. */
export type FormKeys = Record<PaymentAction, string>;

interface Props {
  paymentId: string;
  currency: string;
  actions: PaymentAction[];
  authorizedMinor: number;
  refundableMinor: number;
  keys: FormKeys;
}

export function PaymentActions({ paymentId, currency, actions, authorizedMinor, refundableMinor, keys }: Props) {
  return (
    <div className={styles.actions}>
      {actions.includes("capture") && (
        <CaptureForm paymentId={paymentId} idempotencyKey={keys.capture} label={formatMinor(authorizedMinor, currency)} />
      )}
      {actions.includes("void") && <VoidForm paymentId={paymentId} idempotencyKey={keys.void} />}
      {actions.includes("refund") && (
        <RefundForm
          paymentId={paymentId}
          idempotencyKey={keys.refund}
          limit={formatMinor(refundableMinor, currency)}
        />
      )}
    </div>
  );
}

function Hidden({ paymentId, idempotencyKey }: { paymentId: string; idempotencyKey: string }) {
  return (
    <>
      <input type="hidden" name="paymentId" value={paymentId} />
      <input type="hidden" name="idempotencyKey" value={idempotencyKey} />
    </>
  );
}

function Result({ state }: { state: ActionResult }) {
  if (state.status === "idle") return null;
  return <Notice tone={state.status === "error" ? "error" : "success"}>{state.message}</Notice>;
}

function CaptureForm({ paymentId, idempotencyKey, label }: { paymentId: string; idempotencyKey: string; label: string }) {
  const [state, action] = useActionState(capturePayment, IDLE);
  return (
    <form action={action} className={styles.block}>
      <h3>Capture</h3>
      <p className="tr-muted">Moves the authorized amount to your balance.</p>
      <Hidden paymentId={paymentId} idempotencyKey={idempotencyKey} />
      <div>
        <SubmitButton pendingLabel="Capturing…">
          <Icon icon={Check} />
          Capture {label}
        </SubmitButton>
      </div>
      <Result state={state} />
    </form>
  );
}

function VoidForm({ paymentId, idempotencyKey }: { paymentId: string; idempotencyKey: string }) {
  const [state, action] = useActionState(voidPayment, IDLE);
  const [confirming, setConfirming] = useState(false);
  return (
    <form action={action} className={styles.block}>
      <h3>Void</h3>
      <p className="tr-muted">Releases the authorization. No money moves, and the payment cannot be captured afterwards.</p>
      <Hidden paymentId={paymentId} idempotencyKey={idempotencyKey} />
      <div className="tr-row">
        {confirming ? (
          <>
            <SubmitButton variant="dangerSolid" pendingLabel="Voiding…">
              <Icon icon={Ban} />
              Confirm void
            </SubmitButton>
            <button type="button" className="tr-button tr-button--secondary" onClick={() => setConfirming(false)}>
              Keep authorization
            </button>
          </>
        ) : (
          <button type="button" className="tr-button tr-button--danger" onClick={() => setConfirming(true)}>
            <Icon icon={Ban} />
            Void authorization
          </button>
        )}
      </div>
      <Result state={state} />
    </form>
  );
}

function RefundForm({ paymentId, idempotencyKey, limit }: { paymentId: string; idempotencyKey: string; limit: string }) {
  // Controlled, so a rejected amount stays in the field; cleared once the refund went through.
  const [amount, setAmount] = useState("");
  const [state, action] = useActionState(async (previous: ActionResult, form: FormData) => {
    const result = await refundPayment(previous, form);
    if (result.status === "done") setAmount("");
    return result;
  }, IDLE);
  return (
    <form action={action} className={styles.block}>
      <h3>Refund</h3>
      <p className="tr-muted">Sends money back to the payer from your balance. Partial refunds add up.</p>
      <Hidden paymentId={paymentId} idempotencyKey={idempotencyKey} />
      <div className="tr-row">
        <div className="tr-field">
          <label htmlFor="refund-amount" className="tr-field__label">
            Amount (R$)
          </label>
          <input
            id="refund-amount"
            name="amount"
            inputMode="decimal"
            autoComplete="off"
            placeholder="0,00"
            required
            value={amount}
            onChange={(event) => setAmount(event.target.value)}
            className={`tr-input tr-num ${styles.amount}`}
            aria-describedby="refund-limit"
            aria-invalid={state.status === "error" ? true : undefined}
          />
          <span id="refund-limit" className="tr-field__hint">
            Up to {limit}
          </span>
        </div>
        <div className={styles.submit}>
          <SubmitButton pendingLabel="Refunding…">
            <Icon icon={Undo2} />
            Refund
          </SubmitButton>
        </div>
      </div>
      <Result state={state} />
    </form>
  );
}
