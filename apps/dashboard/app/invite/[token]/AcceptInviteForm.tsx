"use client";

import { Icon, Notice, SubmitButton } from "@heitorschleder/trama";
import { UserCheck } from "lucide-react";
import { useActionState } from "react";
import { acceptInvite, type AcceptState } from "./actions";

const INITIAL: AcceptState = { error: null };

export function AcceptInviteForm({ token, email }: { token: string; email: string }) {
  const [state, action] = useActionState(acceptInvite, INITIAL);
  return (
    <form action={action} className="tr-stack">
      <input type="hidden" name="token" value={token} />
      <div className="tr-field">
        <label htmlFor="invite-email" className="tr-field__label">
          E-mail address
        </label>
        <input id="invite-email" type="email" value={email} readOnly autoComplete="username" className="tr-input" />
      </div>
      <div className="tr-field">
        <label htmlFor="name" className="tr-field__label">
          Your name
        </label>
        <input id="name" name="name" required maxLength={120} autoComplete="name" className="tr-input" />
      </div>
      <div className="tr-field">
        <label htmlFor="password" className="tr-field__label">
          Password
        </label>
        <input
          id="password"
          name="password"
          type="password"
          required
          minLength={10}
          maxLength={128}
          autoComplete="new-password"
          className="tr-input"
          aria-describedby="password-hint"
          aria-invalid={state.error ? true : undefined}
        />
        <span id="password-hint" className="tr-field__hint">
          At least 10 characters.
        </span>
      </div>
      {state.error && <Notice tone="error">{state.error}</Notice>}
      <SubmitButton pendingLabel="Joining…">
        <Icon icon={UserCheck} />
        Join and sign in
      </SubmitButton>
    </form>
  );
}
