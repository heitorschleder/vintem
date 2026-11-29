"use client";

import { useActionState } from "react";
import { Notice } from "@/components/Notice";
import { SubmitButton } from "@/components/SubmitButton";
import controls from "@/components/controls.module.css";
import { signIn, type SignInState } from "./actions";

const INITIAL: SignInState = { error: null };

export function SignInForm() {
  const [state, action] = useActionState(signIn, INITIAL);
  return (
    <form action={action} className="stack">
      <div className={controls.field}>
        <label htmlFor="apiKey" className={controls.label}>
          API key
        </label>
        <input
          id="apiKey"
          name="apiKey"
          type="password"
          autoComplete="off"
          spellCheck={false}
          required
          className={`${controls.input} mono`}
          aria-invalid={state.error ? true : undefined}
          aria-describedby="apiKey-hint"
        />
        <span id="apiKey-hint" className={controls.hint}>
          Starts with <code>vk_test_</code>. The sample merchant&apos;s key is in the README.
        </span>
      </div>
      {state.error && <Notice tone="error">{state.error}</Notice>}
      <SubmitButton pendingLabel="Checking key…">Sign in</SubmitButton>
    </form>
  );
}
