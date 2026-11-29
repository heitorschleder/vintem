"use client";

import { useActionState, useState } from "react";
import { Notice } from "@/components/Notice";
import { SubmitButton } from "@/components/SubmitButton";
import controls from "@/components/controls.module.css";
import { IDLE } from "@/lib/action-result";
import { revokeKey } from "./actions";

export function RevokeKeyButton({ keyId, label, isSessionKey }: { keyId: string; label: string; isSessionKey: boolean }) {
  const [state, action] = useActionState(revokeKey, IDLE);
  const [confirming, setConfirming] = useState(false);
  // Shown in both states: a failed confirm keeps the confirm controls open.
  const error = state.status === "error" ? <Notice tone="error">{state.message}</Notice> : null;

  if (!confirming) {
    return (
      <div className="stack">
        <div>
          <button
            type="button"
            className={`${controls.button} ${controls.danger}`}
            onClick={() => setConfirming(true)}
            aria-label={`Revoke ${label}`}
          >
            Revoke
          </button>
        </div>
        {error}
      </div>
    );
  }
  return (
    <form action={action} className="stack">
      <input type="hidden" name="keyId" value={keyId} />
      <span>{isSessionKey ? "This signs you out. Revoke?" : "Requests with this key will fail. Revoke?"}</span>
      <div className={controls.row}>
        <SubmitButton variant="dangerSolid" pendingLabel="Revoking…">
          Confirm revoke
        </SubmitButton>
        <button type="button" className={`${controls.button} ${controls.secondary}`} onClick={() => setConfirming(false)}>
          Cancel
        </button>
      </div>
      {error}
    </form>
  );
}
