import { cookies } from "next/headers";
import { redirect } from "next/navigation";

/**
 * The session is a dashboard user's session token (`vs_…`) in an httpOnly cookie: only server code
 * reads it and calls the payments API with it (ADR 0021). Cookies can only change in server actions
 * and route handlers, so a page that finds the session ended redirects to /session/end.
 */
export const SESSION_COOKIE = "vintem_session";

/** Why the sign-in page was opened, with the message it shows. */
export const SIGN_IN_REASONS = {
  "session-ended": "Your session ended. Sign in again.",
  "signed-out": "You are signed out.",
} as const;

export type SignInReason = keyof typeof SIGN_IN_REASONS;

export function isSignInReason(value: unknown): value is SignInReason {
  return typeof value === "string" && Object.hasOwn(SIGN_IN_REASONS, value);
}

export async function readSessionToken(): Promise<string | null> {
  return (await cookies()).get(SESSION_COOKIE)?.value ?? null;
}

/**
 * Before dashboard users (ADR 0021) the cookie held an API key. Such a cookie is an ended session, not
 * credentials to call with: /session/end clears it (a rendering page cannot).
 */
export async function requireSessionToken(): Promise<string> {
  const token = await readSessionToken();
  if (!token) redirect("/login");
  if (!token.startsWith("vs_")) redirect("/session/end?reason=session-ended");
  return token;
}

/** Keeps the token until the payments service expires the session. */
export async function startSession(token: string, expiresAt: string): Promise<void> {
  const seconds = Math.max(0, Math.floor((Date.parse(expiresAt) - Date.now()) / 1000));
  (await cookies()).set(SESSION_COOKIE, token, sessionCookieOptions(seconds));
}

export async function endSession(): Promise<void> {
  (await cookies()).delete(SESSION_COOKIE);
}

function sessionCookieOptions(maxAge: number) {
  return {
    httpOnly: true,
    sameSite: "strict" as const,
    path: "/",
    secure: process.env.DASHBOARD_COOKIE_SECURE === "true",
    maxAge,
  };
}
