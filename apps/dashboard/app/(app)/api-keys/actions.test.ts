import { beforeEach, describe, expect, it, vi } from "vitest";
import { ApiError } from "@/lib/payments-client";

const api = vi.fn();
vi.mock("@/lib/api", () => ({ api: (...args: unknown[]) => api(...args) }));
vi.mock("next/cache", () => ({ revalidatePath: vi.fn() }));
vi.mock("next/navigation", () => ({
  redirect: (url: string) => {
    throw new Error(`REDIRECT ${url}`);
  },
}));

const { createKey, revokeKey } = await import("./actions");

const OTHER_KEY_ID = "5f1c0f4e-2d7b-4a43-9a5e-0c1d2e3f4a5b";

function form(fields: Record<string, string>): FormData {
  const data = new FormData();
  for (const [name, value] of Object.entries(fields)) data.set(name, value);
  return data;
}

beforeEach(() => {
  api.mockReset();
});

describe("createKey", () => {
  it("create returns the key only in the action result", async () => {
    api.mockResolvedValue({
      id: OTHER_KEY_ID,
      label: "Checkout server",
      hint: "Ab12",
      createdAt: "2026-11-29T18:00:00Z",
      key: "vk_test_0123456789abcdefghijABCDEFGHAb12",
    });

    const result = await createKey({ status: "idle" }, form({ label: "  Checkout server " }));

    expect(api).toHaveBeenCalledWith("/api-keys", { method: "POST", body: { label: "Checkout server" } });
    expect(result).toEqual({
      status: "created",
      label: "Checkout server",
      secret: "vk_test_0123456789abcdefghijABCDEFGHAb12",
    });
  });

  it("label is required", async () => {
    const result = await createKey({ status: "idle" }, form({ label: "   " }));

    expect(result).toEqual({ status: "error", message: "Give the key a label, such as the server that will use it." });
    expect(api).not.toHaveBeenCalled();
  });

  it("rejects labels over 100 characters", async () => {
    const result = await createKey({ status: "idle" }, form({ label: "x".repeat(101) }));

    expect(result).toEqual({ status: "error", message: "Labels can have at most 100 characters." });
  });
});

describe("revokeKey", () => {
  it("revokes a key and stays signed in", async () => {
    api.mockResolvedValue(undefined);

    const result = await revokeKey({ status: "idle" }, form({ keyId: OTHER_KEY_ID }));

    expect(api).toHaveBeenCalledWith(`/api-keys/${OTHER_KEY_ID}`, { method: "DELETE" });
    expect(result).toEqual({ status: "done", message: "Key revoked. Requests that use it now get 401." });
  });

  it("explains that the last active key cannot be revoked", async () => {
    api.mockRejectedValue(new ApiError(409, "last-api-key", ""));

    const result = await revokeKey({ status: "idle" }, form({ keyId: OTHER_KEY_ID }));

    expect(result).toEqual({
      status: "error",
      message: "This is your only active key. Create another key before revoking it.",
    });
  });

  it("rejects a malformed key id", async () => {
    const result = await revokeKey({ status: "idle" }, form({ keyId: "nope" }));

    expect(result).toEqual({ status: "error", message: "This form is out of date. Reload the page and try again." });
    expect(api).not.toHaveBeenCalled();
  });
});
