import { cache } from "react";
import { redirect } from "next/navigation";
import { ApiError, paymentsFetch, type FetchOptions } from "./payments-client";
import { endSession, requireSessionToken } from "./session";
import type { MerchantView } from "./types";

/** Calls the payments API as the signed-in user. A rejected session token ends the session. */
export async function api<T>(path: string, options: FetchOptions = {}): Promise<T> {
  const token = await requireSessionToken();
  try {
    return await paymentsFetch<T>(token, path, options);
  } catch (error) {
    if (error instanceof ApiError && error.status === 401) await signOutEndedSession();
    throw error;
  }
}

/**
 * Server actions can delete the cookie and redirect straight to sign-in. A page that is rendering
 * cannot change cookies (Next.js throws), so it goes through the /session/end route handler.
 */
async function signOutEndedSession(): Promise<never> {
  let cookieDeleted = true;
  try {
    await endSession();
  } catch {
    cookieDeleted = false;
  }
  redirect(cookieDeleted ? "/login?reason=session-ended" : "/session/end?reason=session-ended");
}

/** The signed-in merchant, fetched once per request. */
export const getMerchant = cache(() => api<MerchantView>("/merchant"));
