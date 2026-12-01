"use client";

import { Icon, Notice, SubmitButton } from "@heitorschleder/trama";
import { Trash2 } from "lucide-react";
import { useActionState, useState } from "react";
import { IDLE } from "@/lib/action-result";
import { deleteEndpoint } from "./actions";

export function DeleteEndpointButton({ endpointId, url }: { endpointId: string; url: string }) {
  const [state, action] = useActionState(deleteEndpoint, IDLE);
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
            aria-label={`Delete endpoint ${url}`}
          >
            <Icon icon={Trash2} />
            Delete
          </button>
        </div>
        {error}
      </div>
    );
  }
  return (
    <form action={action} className="tr-stack">
      <input type="hidden" name="endpointId" value={endpointId} />
      <span>Pending deliveries to it are marked failed. Delete?</span>
      <div className="tr-row">
        <SubmitButton variant="dangerSolid" pendingLabel="Deleting…">
          <Icon icon={Trash2} />
          Confirm delete
        </SubmitButton>
        <button type="button" className="tr-button tr-button--secondary" onClick={() => setConfirming(false)}>
          Cancel
        </button>
      </div>
      {error}
    </form>
  );
}
