import { cookies } from "next/headers";
import { redirect } from "next/navigation";

/**
 * The session is the merchant's API key in an httpOnly cookie: only server code reads it and
 * calls the payments API with it (ADR 0010). Cookies can only change in server actions and
 * route handlers, so a page that finds the key invalid redirects to /session/end.
 */
export const SESSION_COOKIE = "vintem_session";
const MAX_AGE_SECONDS = 8 * 60 * 60;

/** Why the sign-in page was opened, with the message it shows. */
export const SIGN_IN_REASONS = {
  "invalid-key": "Your API key is no longer valid. Sign in with an active key.",
  "key-revoked": "You revoked the key this session used. Sign in with another key.",
  "signed-out": "You are signed out.",
} as const;

export type SignInReason = keyof typeof SIGN_IN_REASONS;

export function isSignInReason(value: unknown): value is SignInReason {
  return typeof value === "string" && Object.hasOwn(SIGN_IN_REASONS, value);
}

export async function readApiKey(): Promise<string | null> {
  return (await cookies()).get(SESSION_COOKIE)?.value ?? null;
}

export async function requireApiKey(): Promise<string> {
  const key = await readApiKey();
  if (!key) redirect("/login");
  return key;
}

export async function startSession(apiKey: string): Promise<void> {
  (await cookies()).set(SESSION_COOKIE, apiKey, sessionCookieOptions());
}

export async function endSession(): Promise<void> {
  (await cookies()).delete(SESSION_COOKIE);
}

export function sessionCookieOptions() {
  return {
    httpOnly: true,
    sameSite: "strict" as const,
    path: "/",
    secure: process.env.DASHBOARD_COOKIE_SECURE === "true",
    maxAge: MAX_AGE_SECONDS,
  };
}
