"use server";

import { revalidatePath } from "next/cache";
import { redirect } from "next/navigation";
import { done, failed, formText, fromError, type ActionResult, type CreateResult } from "@/lib/action-result";
import { api } from "@/lib/api";
import { endSession } from "@/lib/session";
import type { IssuedKey, MerchantView } from "@/lib/types";

const MAX_LABEL = 100;
const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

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

/** Revoking the key this session uses also ends the session. */
export async function revokeKey(_previous: ActionResult, form: FormData): Promise<ActionResult> {
  const keyId = formText(form, "keyId");
  if (!UUID.test(keyId)) return failed("This form is out of date. Reload the page and try again.");
  let ownKey: boolean;
  try {
    const merchant = await api<MerchantView>("/merchant");
    ownKey = merchant.apiKeyId === keyId;
    await api<void>(`/api-keys/${keyId}`, { method: "DELETE" });
  } catch (error) {
    return fromError(error);
  }
  if (ownKey) {
    await endSession();
    redirect("/login?reason=key-revoked");
  }
  revalidatePath("/api-keys");
  return done("Key revoked. Requests that use it now get 401.");
}
