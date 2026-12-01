"use client";

import { Icon, Notice, SubmitButton } from "@heitorschleder/trama";
import { LogIn } from "lucide-react";
import { useActionState } from "react";
import { signIn, type SignInState } from "./actions";

const INITIAL: SignInState = { error: null };

export function SignInForm() {
  const [state, action] = useActionState(signIn, INITIAL);
  return (
    <form action={action} className="tr-stack">
      <div className="tr-field">
        <label htmlFor="apiKey" className="tr-field__label">
          API key
        </label>
        <input
          id="apiKey"
          name="apiKey"
          type="password"
          autoComplete="off"
          spellCheck={false}
          required
          className={`tr-input tr-mono`}
          aria-invalid={state.error ? true : undefined}
          aria-describedby="apiKey-hint"
        />
        <span id="apiKey-hint" className="tr-field__hint">
          Starts with <code>vk_test_</code>. The sample merchant&apos;s key is in the README.
        </span>
      </div>
      {state.error && <Notice tone="error">{state.error}</Notice>}
      <SubmitButton pendingLabel="Checking key…">
          <Icon icon={LogIn} />
          Sign in
        </SubmitButton>
    </form>
  );
}
