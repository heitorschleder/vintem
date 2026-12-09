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

const { acceptInvite } = await import("./actions");

const TOKEN = "vi_" + "a".repeat(43);

function form(fields: Record<string, string>): FormData {
  const data = new FormData();
  for (const [name, value] of Object.entries(fields)) data.set(name, value);
  return data;
}

beforeEach(() => {
  startSession.mockReset();
  paymentsFetch.mockReset();
});

describe("acceptInvite", () => {
  it("creates the user, starts the session and opens payments", async () => {
    paymentsFetch.mockResolvedValue({ token: "vs_new", expiresAt: "2026-12-09T08:00:00Z" });

    await expect(
      acceptInvite({ error: null }, form({ token: TOKEN, name: " Caio Lima ", password: "a long password" })),
    ).rejects.toThrow("REDIRECT /payments");
    expect(paymentsFetch).toHaveBeenCalledWith(null, `/invites/${TOKEN}/accept`, {
      method: "POST",
      body: { name: "Caio Lima", password: "a long password" },
    });
    expect(startSession).toHaveBeenCalledWith("vs_new", "2026-12-09T08:00:00Z");
  });

  it("checks name and password length first", async () => {
    expect(await acceptInvite({ error: null }, form({ token: TOKEN, name: " ", password: "a long password" }))).toEqual({
      error: "Enter your name.",
    });
    expect(await acceptInvite({ error: null }, form({ token: TOKEN, name: "Caio", password: "short" }))).toEqual({
      error: "Use a password of 10 to 72 characters (accented letters count as two).",
    });
    expect(await acceptInvite({ error: null }, form({ token: TOKEN, name: "Caio", password: "ç".repeat(40) }))).toEqual({
      error: "Use a password of 10 to 72 characters (accented letters count as two).",
    });
    expect(paymentsFetch).not.toHaveBeenCalled();
  });

  it("rejects a malformed token without calling the API", async () => {
    expect(await acceptInvite({ error: null }, form({ token: "../admin", name: "Caio", password: "a long password" }))).toEqual({
      error: "This invite link is not valid or has expired. Ask an owner of the account for a new one.",
    });
    expect(paymentsFetch).not.toHaveBeenCalled();
  });

  it("explains an invite that is gone", async () => {
    paymentsFetch.mockRejectedValue(new ApiError(404, "invite-not-found", ""));

    expect(await acceptInvite({ error: null }, form({ token: TOKEN, name: "Caio", password: "a long password" }))).toEqual({
      error: "This invite link is not valid or has expired. Ask an owner of the account for a new one.",
    });
  });
});
