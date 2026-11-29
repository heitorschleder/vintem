"use server";

import { redirect } from "next/navigation";
import { ApiError, paymentsFetch } from "@/lib/payments-client";
import { problemMessage } from "@/lib/problems";
import { startSession } from "@/lib/session";
import type { MerchantView } from "@/lib/types";

export interface SignInState {
  error: string | null;
}

const KEY_FORMAT = /^vk_test_[A-Za-z0-9]{32}$/;

/** Checks the key against the payments API before it becomes the session. */
export async function signIn(_previous: SignInState, form: FormData): Promise<SignInState> {
  const key = String(form.get("apiKey") ?? "").trim();
  if (!KEY_FORMAT.test(key)) {
    return { error: "API keys start with vk_test_ followed by 32 letters and digits." };
  }
  try {
    await paymentsFetch<MerchantView>(key, "/merchant");
  } catch (error) {
    if (error instanceof ApiError) {
      return { error: error.status === 401 ? "This API key is not valid." : problemMessage(error) };
    }
    throw error;
  }
  await startSession(key);
  redirect("/payments");
}
