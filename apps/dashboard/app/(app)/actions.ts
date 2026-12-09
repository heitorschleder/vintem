"use server";

import { redirect } from "next/navigation";
import { paymentsFetch } from "@/lib/payments-client";
import { endSession, readSessionToken } from "@/lib/session";

/** Ends the session on the payments service too; the cookie goes even if that call fails. */
export async function signOut(): Promise<void> {
  const token = await readSessionToken();
  if (token) {
    await paymentsFetch<void>(token, "/sessions/current", { method: "DELETE" }).catch(() => undefined);
  }
  await endSession();
  redirect("/login?reason=signed-out");
}
