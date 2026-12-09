"use server";

import { revalidatePath } from "next/cache";
import { done, failed, formText, fromError, type ActionResult, type CreateResult } from "@/lib/action-result";
import { api } from "@/lib/api";
import { isUuid } from "@/lib/ids";
import type { IssuedKey } from "@/lib/types";

const MAX_LABEL = 100;

/** The new key is returned to the form once and never stored or put in a URL by the dashboard. */
export async function createKey(_previous: CreateResult, form: FormData): Promise<CreateResult> {
  const label = formText(form, "label");
  if (!label) return failed("Give the key a label, such as the server that will use it.");
  if (label.length > MAX_LABEL) return failed(`Labels can have at most ${MAX_LABEL} characters.`);
  try {
    const issued = await api<IssuedKey>("/api-keys", { method: "POST", body: { label } });
    revalidatePath("/api-keys");
    return { status: "created", label: issued.label, secret: issued.key };
  } catch (error) {
    return fromError(error);
  }
}

export async function revokeKey(_previous: ActionResult, form: FormData): Promise<ActionResult> {
  const keyId = formText(form, "keyId");
  if (!isUuid(keyId)) return failed("This form is out of date. Reload the page and try again.");
  try {
    await api<void>(`/api-keys/${keyId}`, { method: "DELETE" });
  } catch (error) {
    return fromError(error);
  }
  revalidatePath("/api-keys");
  return done("Key revoked. Requests that use it now get 401.");
}
