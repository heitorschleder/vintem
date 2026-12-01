"use client";

import { Icon, Notice, SubmitButton } from "@heitorschleder/trama";
import { RotateCw } from "lucide-react";
import { useActionState } from "react";
import { IDLE } from "@/lib/action-result";
import { retryDelivery } from "./actions";

export function RetryDeliveryButton({ deliveryId }: { deliveryId: string }) {
  const [state, action] = useActionState(retryDelivery, IDLE);
  return (
    <form action={action} className="tr-stack">
      <input type="hidden" name="deliveryId" value={deliveryId} />
      <div>
        <SubmitButton pendingLabel="Scheduling…">
        <Icon icon={RotateCw} />
        Retry now
      </SubmitButton>
      </div>
      {state.status !== "idle" && (
        <Notice tone={state.status === "error" ? "error" : "success"}>{state.message}</Notice>
      )}
    </form>
  );
}
