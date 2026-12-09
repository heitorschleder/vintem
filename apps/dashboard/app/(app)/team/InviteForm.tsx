"use client";

import { Icon, Notice, SecretReveal, SubmitButton } from "@heitorschleder/trama";
import { UserPlus } from "lucide-react";
import { useActionState } from "react";
import { IDLE } from "@/lib/action-result";
import { formatDateTime } from "@/lib/dates";
import { ROLE_LABELS } from "@/lib/roles";
import { inviteMember, type InviteResult } from "./actions";
import styles from "./team.module.css";

/** The link is built in the browser from the page's own origin, so it is right behind any host or port. */
export function InviteForm() {
  const [state, action] = useActionState<InviteResult, FormData>(inviteMember, IDLE);
  return (
    <form action={action} className="tr-stack">
      <div className="tr-row">
        <div className={`tr-field ${styles.emailField}`}>
          <label htmlFor="invite-email" className="tr-field__label">
            E-mail address
          </label>
          <input
            id="invite-email"
            name="email"
            type="email"
            required
            maxLength={254}
            autoComplete="off"
            className="tr-input"
            aria-invalid={state.status === "error" ? true : undefined}
          />
        </div>
        <div className="tr-field">
          <label htmlFor="invite-role" className="tr-field__label">
            Role
          </label>
          <select id="invite-role" name="role" defaultValue="VIEWER" className={`tr-input ${styles.select}`}>
            <option value="VIEWER">Viewer: reads everything</option>
            <option value="OWNER">Owner: also changes things</option>
          </select>
        </div>
        <div className={styles.submit}>
          <SubmitButton pendingLabel="Inviting…">
            <Icon icon={UserPlus} />
            Create invite link
          </SubmitButton>
        </div>
      </div>
      {state.status === "error" && <Notice tone="error">{state.message}</Notice>}
      {state.status === "invited" && (
        <>
          <SecretReveal
            title={`Invite link for ${state.email} (${ROLE_LABELS[state.role]})`}
            secret={`${window.location.origin}/invite/${state.token}`}
          />
          <p className="tr-muted">
            The sandbox sends no e-mail: send this link yourself. It works once, until {formatDateTime(state.expiresAt)}.
          </p>
        </>
      )}
    </form>
  );
}
