import { describe, expect, it } from "vitest";
import { GET } from "./route";

describe("GET /session/end", () => {
  it("deletes the session cookie and sends the visitor to sign in with the reason", async () => {
    const response = GET(new Request("http://dashboard.test/session/end?reason=session-ended"));

    expect(response.status).toBe(303);
    // Relative: behind Docker, request.url carries the container address (0.0.0.0:3000), not the host.
    expect(response.headers.get("location")).toBe("/login?reason=session-ended");
    expect(response.headers.get("set-cookie")).toMatch(/^vintem_session=;.*Max-Age=0/);
  });

  it("drops reasons it does not know", async () => {
    const response = GET(new Request("http://dashboard.test/session/end?reason=<script>"));

    expect(response.headers.get("location")).toBe("/login");
  });
});
