import { NextResponse } from "next/server";
import { isSignInReason, SESSION_COOKIE } from "@/lib/session";

/** Ends the session and opens the sign-in page; used where a page cannot change cookies itself. */
export function GET(request: Request): NextResponse {
  const reason = new URL(request.url).searchParams.get("reason");
  const target = new URL("/login", request.url);
  if (isSignInReason(reason)) target.searchParams.set("reason", reason);
  const response = NextResponse.redirect(target, 303);
  response.cookies.set(SESSION_COOKIE, "", { path: "/", maxAge: 0 });
  return response;
}
