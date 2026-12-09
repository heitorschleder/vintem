"use server";

import { redirect } from "next/navigation";
import { ApiError, paymentsFetch } from "@/lib/payments-client";
import { signInError } from "@/lib/problems";
import { startSession } from "@/lib/session";
import type { SessionCreated } from "@/lib/types";

export interface SignInState {
  error: string | null;
}

/** Signs in with the payments API; the session token becomes the cookie, the password goes nowhere else. */
export async function signIn(_previous: SignInState, form: FormData): Promise<SignInState> {
  const email = String(form.get("email") ?? "").trim();
  const password = String(form.get("password") ?? "");
  if (!email || !password) return { error: "Enter your e-mail address and password." };
  let session: SessionCreated;
  try {
    session = await paymentsFetch<SessionCreated>(null, "/sessions", { method: "POST", body: { email, password } });
  } catch (error) {
    if (error instanceof ApiError) return { error: signInError(error) };
    throw error;
  }
  await startSession(session.token, session.expiresAt);
  redirect("/payments");
}
