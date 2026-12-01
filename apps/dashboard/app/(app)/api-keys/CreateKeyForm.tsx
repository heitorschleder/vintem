"use client";

import { Icon, Notice, SecretReveal, SubmitButton } from "@heitorschleder/trama";
import { Plus } from "lucide-react";
import { useActionState } from "react";
import { IDLE, type CreateResult } from "@/lib/action-result";
import { createKey } from "./actions";

export function CreateKeyForm() {
  const [state, action] = useActionState<CreateResult, FormData>(createKey, IDLE);
  return (
    <form action={action} className="tr-stack">
      <div className="tr-row">
        <div className="tr-field">
          <label htmlFor="key-label" className="tr-field__label">
            Label
          </label>
          <input
            id="key-label"
            name="label"
            maxLength={100}
            required
            autoComplete="off"
            placeholder="Checkout server"
            className="tr-input"
            aria-invalid={state.status === "error" ? true : undefined}
          />
        </div>
        <SubmitButton pendingLabel="Creating…">
          <Icon icon={Plus} />
          Create key
        </SubmitButton>
      </div>
      {state.status === "error" && <Notice tone="error">{state.message}</Notice>}
      {state.status === "created" && <SecretReveal title={`New key “${state.label}”`} secret={state.secret} />}
    </form>
  );
}
