import { cache } from "react";
import { redirect } from "next/navigation";
import { ApiError, paymentsFetch, type FetchOptions } from "./payments-client";
import { endSession, requireApiKey } from "./session";
import type { MerchantView } from "./types";

/** Calls the payments API as the signed-in merchant. A rejected key ends the session. */
export async function api<T>(path: string, options: FetchOptions = {}): Promise<T> {
  const key = await requireApiKey();
  try {
    return await paymentsFetch<T>(key, path, options);
  } catch (error) {
    if (error instanceof ApiError && error.status === 401) await signOutRejectedKey();
    throw error;
  }
}

/**
 * Server actions can delete the cookie and redirect straight to sign-in. A page that is rendering
 * cannot change cookies (Next.js throws), so it goes through the /session/end route handler.
 */
async function signOutRejectedKey(): Promise<never> {
  let cookieDeleted = true;
  try {
    await endSession();
  } catch {
    cookieDeleted = false;
  }
  redirect(cookieDeleted ? "/login?reason=invalid-key" : "/session/end?reason=invalid-key");
}

/** The signed-in merchant, fetched once per request. */
export const getMerchant = cache(() => api<MerchantView>("/merchant"));
