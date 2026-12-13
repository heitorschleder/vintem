"use client";

import { Icon, Notice, SubmitButton } from "@heitorschleder/trama";
import { QrCode } from "lucide-react";
import { useActionState } from "react";
import { IDLE, type ActionResult } from "@/lib/action-result";
import { showPix } from "./actions";

export function ShowPixForm({ linkId }: { linkId: string }) {
  const [state, action] = useActionState<ActionResult, FormData>(showPix, IDLE);
  return (
    <form action={action} className="tr-stack">
      <input type="hidden" name="linkId" value={linkId} />
      <div>
        <SubmitButton pendingLabel="Generating…">
          <Icon icon={QrCode} />
          Show Pix code
        </SubmitButton>
      </div>
      {state.status === "error" && <Notice tone="error">{state.message}</Notice>}
    </form>
  );
}
