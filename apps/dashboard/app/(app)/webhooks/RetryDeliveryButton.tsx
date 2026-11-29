"use client";

import { useActionState } from "react";
import { Notice } from "@/components/Notice";
import { SubmitButton } from "@/components/SubmitButton";
import { IDLE } from "@/lib/action-result";
import { retryDelivery } from "./actions";

export function RetryDeliveryButton({ deliveryId }: { deliveryId: string }) {
  const [state, action] = useActionState(retryDelivery, IDLE);
  return (
    <form action={action} className="stack">
      <input type="hidden" name="deliveryId" value={deliveryId} />
      <div>
        <SubmitButton pendingLabel="Scheduling…">Retry now</SubmitButton>
      </div>
      {state.status !== "idle" && (
        <Notice tone={state.status === "error" ? "error" : "success"}>{state.message}</Notice>
      )}
    </form>
  );
}
