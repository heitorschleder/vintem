"use client";

import { Icon, Notice, SubmitButton } from "@heitorschleder/trama";
import { UserMinus } from "lucide-react";
import { useActionState, useState } from "react";
import { IDLE } from "@/lib/action-result";
import { removeMember } from "./actions";

export function RemoveMemberButton({ userId, name }: { userId: string; name: string }) {
  const [state, action] = useActionState(removeMember, IDLE);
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
            aria-label={`Remove ${name}`}
          >
            <Icon icon={UserMinus} />
            Remove
          </button>
        </div>
        {error}
      </div>
    );
  }
  return (
    <form action={action} className="tr-stack">
      <input type="hidden" name="userId" value={userId} />
      <span>{name} loses access at once. Remove?</span>
      <div className="tr-row">
        <SubmitButton variant="dangerSolid" pendingLabel="Removing…">
          <Icon icon={UserMinus} />
          Confirm remove
        </SubmitButton>
        <button type="button" className="tr-button tr-button--secondary" onClick={() => setConfirming(false)}>
          Cancel
        </button>
      </div>
      {error}
    </form>
  );
}
