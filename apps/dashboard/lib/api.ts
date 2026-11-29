import { cache } from "react";
import { redirect } from "next/navigation";
import { ApiError, paymentsFetch, type FetchOptions } from "./payments-client";
import { requireApiKey } from "./session";
import type { MerchantView } from "./types";

/** Calls the payments API as the signed-in merchant. A rejected key ends the session. */
export async function api<T>(path: string, options: FetchOptions = {}): Promise<T> {
  const key = await requireApiKey();
  try {
    return await paymentsFetch<T>(key, path, options);
  } catch (error) {
    if (error instanceof ApiError && error.status === 401) redirect("/session/end?reason=invalid-key");
    throw error;
  }
}

/** The signed-in merchant, fetched once per request. */
export const getMerchant = cache(() => api<MerchantView>("/merchant"));
