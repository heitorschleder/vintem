"use client";

import { Icon, Notice, SubmitButton } from "@heitorschleder/trama";
import { CreditCard } from "lucide-react";
import { useActionState } from "react";
import { IDLE, type ActionResult } from "@/lib/action-result";
import { payByCard } from "./actions";
import styles from "./pay.module.css";

/**
 * {@code idempotencyKey} is minted when the page renders: a double click or a resubmitted form
 * pays once. After a decline the page re-renders with a new key, so another card is a new attempt.
 */
export function CardForm({ linkId, idempotencyKey, amount }: { linkId: string; idempotencyKey: string; amount: string }) {
  const [state, action] = useActionState<ActionResult, FormData>(payByCard, IDLE);
  return (
    <form action={action} className="tr-stack" aria-label="Pay by card">
      <input type="hidden" name="linkId" value={linkId} />
      <input type="hidden" name="idempotencyKey" value={idempotencyKey} />
      <div className="tr-field">
        <label htmlFor="card-number" className="tr-field__label">
          Card number
        </label>
        <input
          id="card-number"
          name="number"
          required
          inputMode="numeric"
          autoComplete="cc-number"
          className="tr-input tr-mono"
        />
      </div>
      <div className={styles.cardRow}>
        <div className="tr-field">
          <label htmlFor="card-expiry" className="tr-field__label">
            Expiry (MM/YY)
          </label>
          <input
            id="card-expiry"
            name="expiry"
            required
            inputMode="numeric"
            autoComplete="cc-exp"
            placeholder="MM/YY"
            className="tr-input tr-mono"
          />
        </div>
        <div className="tr-field">
          <label htmlFor="card-cvc" className="tr-field__label">
            Security code
          </label>
          <input
            id="card-cvc"
            name="cvc"
            required
            inputMode="numeric"
            autoComplete="cc-csc"
            maxLength={4}
            className="tr-input tr-mono"
          />
        </div>
      </div>
      <div className="tr-field">
        <label htmlFor="card-name" className="tr-field__label">
          Name on the card
        </label>
        <input id="card-name" name="holderName" required autoComplete="cc-name" className="tr-input" />
      </div>
      {state.status === "error" && <Notice tone="error">{state.message}</Notice>}
      {state.status === "done" && <Notice tone="info">{state.message}</Notice>}
      <div>
        <SubmitButton pendingLabel="Paying…">
          <Icon icon={CreditCard} />
          Pay {amount}
        </SubmitButton>
      </div>
    </form>
  );
}
