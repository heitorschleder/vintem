import { beforeEach, describe, expect, it, vi } from "vitest";
import { ApiError } from "@/lib/payments-client";

const startSession = vi.fn();
vi.mock("@/lib/session", () => ({ startSession: (key: string) => startSession(key) }));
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

const VALID = "vk_test_SamplePadariaCentralSandbox00001";

function form(key: string): FormData {
  const data = new FormData();
  data.set("apiKey", key);
  return data;
}

beforeEach(() => {
  startSession.mockReset();
  paymentsFetch.mockReset();
});

describe("signIn", () => {
  it("rejects a malformed key without calling the API", async () => {
    await expect(signIn({ error: null }, form("sk_live_123"))).resolves.toEqual({
      error: "API keys start with vk_test_ followed by 32 letters and digits.",
    });
    expect(paymentsFetch).not.toHaveBeenCalled();
  });

  it("rejects a key the API does not accept", async () => {
    paymentsFetch.mockRejectedValue(new ApiError(401, "unauthenticated", ""));

    await expect(signIn({ error: null }, form(VALID))).resolves.toEqual({ error: "This API key is not valid." });
    expect(startSession).not.toHaveBeenCalled();
  });

  it("explains when the payments service is down", async () => {
    paymentsFetch.mockRejectedValue(new ApiError(0, "unavailable", "ECONNREFUSED"));

    const result = await signIn({ error: null }, form(VALID));
    expect(result.error).toMatch(/cannot be reached/);
  });

  it("starts the session with a trimmed valid key and opens payments", async () => {
    paymentsFetch.mockResolvedValue({ id: "m1", name: "Padaria Central (sample)" });

    await expect(signIn({ error: null }, form(`  ${VALID} `))).rejects.toThrow("REDIRECT /payments");
    expect(paymentsFetch).toHaveBeenCalledWith(VALID, "/merchant");
    expect(startSession).toHaveBeenCalledWith(VALID);
  });
});
