"use client";

import { Icon, Notice, SubmitButton } from "@heitorschleder/trama";
import { Plus } from "lucide-react";
import { useActionState } from "react";
import { IDLE, type ActionResult } from "@/lib/action-result";
import { EXPIRY_PRESETS } from "@/lib/links";
import { createLink } from "./actions";
import styles from "./payment-links.module.css";

export function CreateLinkForm() {
  const [state, action] = useActionState<ActionResult, FormData>(createLink, IDLE);
  return (
    <form action={action} className="tr-stack" aria-label="Create a payment link">
      <div className={styles.fields}>
        <div className={`tr-field ${styles.description}`}>
          <label htmlFor="link-description" className="tr-field__label">
            What the buyer pays for
          </label>
          <input
            id="link-description"
            name="description"
            required
            maxLength={200}
            autoComplete="off"
            className="tr-input"
            aria-describedby="link-description-hint"
          />
          <span id="link-description-hint" className="tr-field__hint">
            Shown to the buyer on the payment page.
          </span>
        </div>
        <div className={`tr-field ${styles.amount}`}>
          <label htmlFor="link-amount" className="tr-field__label">
            Amount (R$)
          </label>
          <input
            id="link-amount"
            name="amount"
            required
            inputMode="decimal"
            autoComplete="off"
            placeholder="0,00"
            className="tr-input tr-num"
          />
        </div>
        <div className="tr-field">
          <label htmlFor="link-expiry" className="tr-field__label">
            Expires
          </label>
          <select id="link-expiry" name="expiry" defaultValue="7d" className={styles.select}>
            {EXPIRY_PRESETS.map((preset) => (
              <option key={preset.value} value={preset.value}>
                {preset.label}
              </option>
            ))}
          </select>
        </div>
        <div className={styles.submit}>
          <SubmitButton pendingLabel="Creating…">
            <Icon icon={Plus} />
            Create link
          </SubmitButton>
        </div>
      </div>
      {state.status === "error" && <Notice tone="error">{state.message}</Notice>}
      {state.status === "done" && <Notice tone="success">{state.message}</Notice>}
    </form>
  );
}
