import { beforeEach, describe, expect, it, vi } from "vitest";
import { ApiError } from "./payments-client";

const cookieJar = new Map<string, string>();
// Pages cannot change cookies while rendering; Next.js throws. Server actions can.
let cookiesReadOnly = false;
vi.mock("next/headers", () => ({
  cookies: async () => ({
    get: (name: string) => (cookieJar.has(name) ? { name, value: cookieJar.get(name) } : undefined),
    set: (name: string, value: string) => cookieJar.set(name, value),
    delete: (name: string) => {
      if (cookiesReadOnly) throw new Error("Cookies can only be modified in a Server Action or Route Handler.");
      cookieJar.delete(name);
    },
  }),
}));
vi.mock("next/navigation", () => ({
  redirect: (url: string) => {
    throw new Error(`REDIRECT ${url}`);
  },
}));
const paymentsFetch = vi.fn();
vi.mock("./payments-client", async (importOriginal) => ({
  ...(await importOriginal<typeof import("./payments-client")>()),
  paymentsFetch: (...args: unknown[]) => paymentsFetch(...args),
}));

const { api } = await import("./api");
const { SESSION_COOKIE } = await import("./session");

beforeEach(() => {
  cookieJar.clear();
  cookiesReadOnly = false;
  paymentsFetch.mockReset();
});

describe("api", () => {
  it("calls the payments API with the session's token", async () => {
    cookieJar.set(SESSION_COOKIE, "vs_session");
    paymentsFetch.mockResolvedValue({ data: [] });

    await expect(api("/api-keys")).resolves.toEqual({ data: [] });
    expect(paymentsFetch).toHaveBeenCalledWith("vs_session", "/api-keys", {});
  });

  it("sends a visitor without a session to the sign-in page", async () => {
    await expect(api("/payments")).rejects.toThrow("REDIRECT /login");
    expect(paymentsFetch).not.toHaveBeenCalled();
  });

  it("401 clears the session and redirects", async () => {
    cookieJar.set(SESSION_COOKIE, "vs_ended");
    paymentsFetch.mockRejectedValue(new ApiError(401, "unauthenticated", ""));

    await expect(api("/payments")).rejects.toThrow("REDIRECT /login?reason=session-ended");
    expect(cookieJar.has(SESSION_COOKIE)).toBe(false);
  });

  it("401 while a page renders ends the session through /session/end", async () => {
    cookieJar.set(SESSION_COOKIE, "vs_ended");
    cookiesReadOnly = true;
    paymentsFetch.mockRejectedValue(new ApiError(401, "unauthenticated", ""));

    await expect(api("/payments")).rejects.toThrow("REDIRECT /session/end?reason=session-ended");
  });

  it("an API-key cookie from before dashboard users ends the session without calling the API", async () => {
    cookieJar.set(SESSION_COOKIE, "vk_test_SamplePadariaCentralSandbox00001");

    await expect(api("/payments")).rejects.toThrow("REDIRECT /session/end?reason=session-ended");
    expect(paymentsFetch).not.toHaveBeenCalled();
  });

  it("passes other API errors through", async () => {
    cookieJar.set(SESSION_COOKIE, "vs_session");
    paymentsFetch.mockRejectedValue(new ApiError(0, "unavailable", "ECONNREFUSED"));

    await expect(api("/payments")).rejects.toMatchObject({ type: "unavailable" });
  });
});
