import { NextResponse } from "next/server";
import { isSignInReason, SESSION_COOKIE } from "@/lib/session";

/**
 * Ends the session and opens the sign-in page; used where a page cannot change cookies itself.
 * The Location is relative: behind Docker, request.url carries the container's own address.
 */
export function GET(request: Request): NextResponse {
  const reason = new URL(request.url).searchParams.get("reason");
  const location = isSignInReason(reason) ? `/login?reason=${reason}` : "/login";
  const response = new NextResponse(null, { status: 303, headers: { Location: location } });
  response.cookies.set(SESSION_COOKIE, "", { path: "/", maxAge: 0 });
  return response;
}
