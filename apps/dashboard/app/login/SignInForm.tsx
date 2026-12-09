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
        <label htmlFor="email" className="tr-field__label">
          E-mail address
        </label>
        <input
          id="email"
          name="email"
          type="email"
          autoComplete="username"
          required
          className="tr-input"
          aria-invalid={state.error ? true : undefined}
        />
      </div>
      <div className="tr-field">
        <label htmlFor="password" className="tr-field__label">
          Password
        </label>
        <input
          id="password"
          name="password"
          type="password"
          autoComplete="current-password"
          required
          className="tr-input"
          aria-invalid={state.error ? true : undefined}
          aria-describedby="password-hint"
        />
        <span id="password-hint" className="tr-field__hint">
          The sample owner and viewer accounts are listed in the README.
        </span>
      </div>
      {state.error && <Notice tone="error">{state.error}</Notice>}
      <SubmitButton pendingLabel="Signing in…">
        <Icon icon={LogIn} />
        Sign in
      </SubmitButton>
    </form>
  );
}
