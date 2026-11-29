"use server";

import { revalidatePath } from "next/cache";
import { redirect } from "next/navigation";
import { done, failed, formText, fromError, type ActionResult, type CreateResult } from "@/lib/action-result";
import { api } from "@/lib/api";
import { isUuid } from "@/lib/ids";
import { ApiError } from "@/lib/payments-client";
import type { CreatedEndpoint, Delivery } from "@/lib/types";

const STALE_FORM = "This form is out of date. Reload the page and try again.";

/** The signing secret comes back once, in this result only. */
export async function addEndpoint(_previous: CreateResult, form: FormData): Promise<CreateResult> {
  const url = formText(form, "url");
  if (!url) return failed("Enter the URL that should receive events.");
  try {
    const endpoint = await api<CreatedEndpoint>("/webhook-endpoints", { method: "POST", body: { url } });
    revalidatePath("/webhooks");
    return { status: "created", label: endpoint.url, secret: endpoint.secret };
  } catch (error) {
    return fromError(error);
  }
}

export async function deleteEndpoint(_previous: ActionResult, form: FormData): Promise<ActionResult> {
  const id = formText(form, "endpointId");
  if (!isUuid(id)) return failed(STALE_FORM);
  try {
    await api<void>(`/webhook-endpoints/${id}`, { method: "DELETE" });
  } catch (error) {
    return fromError(error);
  }
  revalidatePath("/webhooks");
  return done("Endpoint deleted. Its pending deliveries are marked failed.");
}

export async function retryDelivery(_previous: ActionResult, form: FormData): Promise<ActionResult> {
  const id = formText(form, "deliveryId");
  if (!isUuid(id)) return failed(STALE_FORM);
  try {
    await api<Delivery>(`/webhook-deliveries/${id}/retry`, { method: "POST" });
  } catch (error) {
    if (error instanceof ApiError && error.type === "invalid-state") {
      return failed("Only failed deliveries to an endpoint that still exists can be retried. Reload to see its status.");
    }
    return fromError(error);
  }
  // The delivery is PENDING again, so the page no longer shows the retry form that would hold a
  // success message; reopen it with a notice instead.
  revalidatePath("/webhooks");
  redirect(`/webhooks/deliveries/${id}?retried=1`);
}
