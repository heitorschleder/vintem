"use client";

import { Icon, Notice, SubmitButton } from "@heitorschleder/trama";
import { Ban } from "lucide-react";
import { useActionState, useState } from "react";
import { IDLE } from "@/lib/action-result";
import { revokeKey } from "./actions";

export function RevokeKeyButton({ keyId, label, isSessionKey }: { keyId: string; label: string; isSessionKey: boolean }) {
  const [state, action] = useActionState(revokeKey, IDLE);
  const [confirming, setConfirming] = useState(false);
  // Shown in both states: a failed confirm keeps the confirm controls open.
  const error = state.status === "error" ? <Notice tone="error">{state.message}</Notice> : null;

  if (!confirming) {
    return (
      <div className="tr-stack">
        <div>
          <button
            type="button"
            className="tr-button tr-button--danger"
            onClick={() => setConfirming(true)}
            aria-label={`Revoke ${label}`}
          >
            <Icon icon={Ban} />
            Revoke
          </button>
        </div>
        {error}
      </div>
    );
  }
  return (
    <form action={action} className="tr-stack">
      <input type="hidden" name="keyId" value={keyId} />
      <span>{isSessionKey ? "This signs you out. Revoke?" : "Requests with this key will fail. Revoke?"}</span>
      <div className="tr-row">
        <SubmitButton variant="dangerSolid" pendingLabel="Revoking…">
          <Icon icon={Ban} />
          Confirm revoke
        </SubmitButton>
        <button type="button" className="tr-button tr-button--secondary" onClick={() => setConfirming(false)}>
          Cancel
        </button>
      </div>
      {error}
    </form>
  );
}
