import { describe, expect, it } from "vitest";
import { GET } from "./route";

describe("GET /session/end", () => {
  it("deletes the session cookie and sends the visitor to sign in with the reason", async () => {
    const response = GET(new Request("http://dashboard.test/session/end?reason=invalid-key"));

    expect(response.status).toBe(303);
    expect(response.headers.get("location")).toBe("http://dashboard.test/login?reason=invalid-key");
    expect(response.headers.get("set-cookie")).toMatch(/^vintem_session=;.*Max-Age=0/);
  });

  it("drops reasons it does not know", async () => {
    const response = GET(new Request("http://dashboard.test/session/end?reason=<script>"));

    expect(response.headers.get("location")).toBe("http://dashboard.test/login");
  });
});
