"use client";

import { useActionState } from "react";
import { Notice } from "@/components/Notice";
import { SecretReveal } from "@/components/SecretReveal";
import { SubmitButton } from "@/components/SubmitButton";
import controls from "@/components/controls.module.css";
import { IDLE, type CreateResult } from "@/lib/action-result";
import { createKey } from "./actions";

export function CreateKeyForm() {
  const [state, action] = useActionState<CreateResult, FormData>(createKey, IDLE);
  return (
    <form action={action} className="stack">
      <div className={controls.row}>
        <div className={controls.field}>
          <label htmlFor="key-label" className={controls.label}>
            Label
          </label>
          <input
            id="key-label"
            name="label"
            maxLength={100}
            required
            autoComplete="off"
            placeholder="Checkout server"
            className={controls.input}
            aria-invalid={state.status === "error" ? true : undefined}
          />
        </div>
        <SubmitButton pendingLabel="Creating…">Create key</SubmitButton>
      </div>
      {state.status === "error" && <Notice tone="error">{state.message}</Notice>}
      {state.status === "created" && <SecretReveal title={`New key “${state.label}”`} secret={state.secret} />}
    </form>
  );
}
