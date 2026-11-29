"use client";

import { useActionState, useState } from "react";
import { Notice } from "@/components/Notice";
import { SubmitButton } from "@/components/SubmitButton";
import controls from "@/components/controls.module.css";
import { IDLE } from "@/lib/action-result";
import { deleteEndpoint } from "./actions";

export function DeleteEndpointButton({ endpointId, url }: { endpointId: string; url: string }) {
  const [state, action] = useActionState(deleteEndpoint, IDLE);
  const [confirming, setConfirming] = useState(false);

  if (!confirming) {
    return (
      <div className="stack">
        <div>
          <button
            type="button"
            className={`${controls.button} ${controls.danger}`}
            onClick={() => setConfirming(true)}
            aria-label={`Delete endpoint ${url}`}
          >
            Delete
          </button>
        </div>
        {state.status === "error" && <Notice tone="error">{state.message}</Notice>}
      </div>
    );
  }
  return (
    <form action={action} className="stack">
      <input type="hidden" name="endpointId" value={endpointId} />
      <span>Pending deliveries to it are marked failed. Delete?</span>
      <div className={controls.row}>
        <SubmitButton variant="dangerSolid" pendingLabel="Deleting…">
          Confirm delete
        </SubmitButton>
        <button type="button" className={`${controls.button} ${controls.secondary}`} onClick={() => setConfirming(false)}>
          Cancel
        </button>
      </div>
    </form>
  );
}
