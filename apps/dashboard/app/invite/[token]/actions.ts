"use server";

import { redirect } from "next/navigation";
import { INVITE_GONE, isInviteToken } from "@/lib/invites";
import { ApiError, paymentsFetch } from "@/lib/payments-client";
import { signInError } from "@/lib/problems";
import { startSession } from "@/lib/session";
import type { SessionCreated } from "@/lib/types";

export interface AcceptState {
  error: string | null;
}

const MIN_PASSWORD = 10;

/** Creates the user from the invite and signs them in; the payments service deletes the invite. */
export async function acceptInvite(_previous: AcceptState, form: FormData): Promise<AcceptState> {
  const token = String(form.get("token") ?? "");
  const name = String(form.get("name") ?? "").trim();
  const password = String(form.get("password") ?? "");
  if (!isInviteToken(token)) return { error: INVITE_GONE };
  if (!name) return { error: "Enter your name." };
  if (password.length < MIN_PASSWORD) return { error: `Use a password of at least ${MIN_PASSWORD} characters.` };
  let session: SessionCreated;
  try {
    session = await paymentsFetch<SessionCreated>(null, `/invites/${token}/accept`, {
      method: "POST",
      body: { name, password },
    });
  } catch (error) {
    if (error instanceof ApiError) return { error: error.type === "invite-not-found" ? INVITE_GONE : signInError(error) };
    throw error;
  }
  await startSession(session.token, session.expiresAt);
  redirect("/payments");
}
