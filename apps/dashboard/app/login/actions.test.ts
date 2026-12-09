import { beforeEach, describe, expect, it, vi } from "vitest";
import { ApiError } from "@/lib/payments-client";

const startSession = vi.fn();
vi.mock("@/lib/session", () => ({
  startSession: (token: string, expiresAt: string) => startSession(token, expiresAt),
}));
vi.mock("next/navigation", () => ({
  redirect: (url: string) => {
    throw new Error(`REDIRECT ${url}`);
  },
}));
const paymentsFetch = vi.fn();
vi.mock("@/lib/payments-client", async (importOriginal) => ({
  ...(await importOriginal<typeof import("@/lib/payments-client")>()),
  paymentsFetch: (...args: unknown[]) => paymentsFetch(...args),
}));

const { signIn } = await import("./actions");

function form(email: string, password: string): FormData {
  const data = new FormData();
  data.set("email", email);
  data.set("password", password);
  return data;
}

beforeEach(() => {
  startSession.mockReset();
  paymentsFetch.mockReset();
});

describe("signIn", () => {
  it("asks for both fields without calling the API", async () => {
    await expect(signIn({ error: null }, form(" ", "secret"))).resolves.toEqual({
      error: "Enter your e-mail address and password.",
    });
    await expect(signIn({ error: null }, form("ana@example.com", ""))).resolves.toEqual({
      error: "Enter your e-mail address and password.",
    });
    expect(paymentsFetch).not.toHaveBeenCalled();
  });

  it("says when the e-mail or password is wrong", async () => {
    paymentsFetch.mockRejectedValue(new ApiError(401, "invalid-credentials", ""));

    await expect(signIn({ error: null }, form("ana@example.com", "wrong"))).resolves.toEqual({
      error: "E-mail address or password is wrong.",
    });
    expect(startSession).not.toHaveBeenCalled();
  });

  it("says how long a locked address waits", async () => {
    paymentsFetch.mockRejectedValue(new ApiError(429, "too-many-attempts", "", 840));

    await expect(signIn({ error: null }, form("ana@example.com", "wrong"))).resolves.toEqual({
      error: "Too many failed sign-ins. Try again in 14 minutes.",
    });
  });

  it("explains when the payments service is down", async () => {
    paymentsFetch.mockRejectedValue(new ApiError(0, "unavailable", "ECONNREFUSED"));

    const result = await signIn({ error: null }, form("ana@example.com", "secret"));
    expect(result.error).toMatch(/cannot be reached/);
  });

  it("starts the session with the token and opens payments", async () => {
    paymentsFetch.mockResolvedValue({ token: "vs_token", expiresAt: "2026-12-09T08:00:00Z" });

    await expect(signIn({ error: null }, form(" ana@example.com ", "a password"))).rejects.toThrow("REDIRECT /payments");
    expect(paymentsFetch).toHaveBeenCalledWith(null, "/sessions", {
      method: "POST",
      body: { email: "ana@example.com", password: "a password" },
    });
    expect(startSession).toHaveBeenCalledWith("vs_token", "2026-12-09T08:00:00Z");
  });
});
