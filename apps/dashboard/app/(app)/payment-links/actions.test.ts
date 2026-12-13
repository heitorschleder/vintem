import { beforeEach, describe, expect, it, vi } from "vitest";
import { ApiError } from "@/lib/payments-client";

const api = vi.fn();
vi.mock("@/lib/api", () => ({ api: (...args: unknown[]) => api(...args) }));
vi.mock("next/cache", () => ({ revalidatePath: vi.fn() }));

const { createLink } = await import("./actions");

function form(fields: Record<string, string>): FormData {
  const data = new FormData();
  for (const [name, value] of Object.entries(fields)) data.set(name, value);
  return data;
}

beforeEach(() => {
  api.mockReset();
  vi.useFakeTimers();
  vi.setSystemTime(new Date("2026-12-08T12:00:00Z"));
});

describe("createLink", () => {
  it("creates the link with the amount in cents and the chosen expiry", async () => {
    api.mockResolvedValue({ id: "l1", description: "Cesta de Natal", amountMinor: 4990, currency: "BRL" });

    const result = await createLink(
      { status: "idle" },
      form({ amount: "49,90", description: " Cesta de Natal ", expiry: "24h" }),
    );

    expect(api).toHaveBeenCalledWith("/payment-links", {
      method: "POST",
      body: { amountMinor: 4990, currency: "BRL", description: "Cesta de Natal", expiresAt: "2026-12-09T12:00:00.000Z" },
    });
    expect(result).toEqual({ status: "done", message: "Link created for Cesta de Natal (R$ 49,90). Copy it from the list below." });
  });

  it("a link that never expires sends no expiry", async () => {
    api.mockResolvedValue({ id: "l1", description: "Assinatura", amountMinor: 1000, currency: "BRL" });
    await createLink({ status: "idle" }, form({ amount: "10", description: "Assinatura", expiry: "none" }));
    expect(api.mock.calls[0]?.[1].body).not.toHaveProperty("expiresAt");
  });

  it("asks for a description", async () => {
    const result = await createLink({ status: "idle" }, form({ amount: "10", description: " ", expiry: "none" }));
    expect(result).toEqual({ status: "error", message: "Enter what the buyer is paying for." });
    expect(api).not.toHaveBeenCalled();
  });

  it("refuses a zero amount", async () => {
    const result = await createLink({ status: "idle" }, form({ amount: "0", description: "Zero", expiry: "none" }));
    expect(result.status).toBe("error");
    expect(api).not.toHaveBeenCalled();
  });

  it("refuses an unknown expiry", async () => {
    const result = await createLink({ status: "idle" }, form({ amount: "10", description: "X", expiry: "90d" }));
    expect(result).toEqual({ status: "error", message: "This form is out of date. Reload the page and try again." });
  });

  it("shows what the API refused", async () => {
    api.mockImplementation(async () => {
      throw new ApiError(403, "forbidden", "viewers can see the dashboard but not change anything; ask an owner");
    });
    const result = await createLink({ status: "idle" }, form({ amount: "10", description: "X", expiry: "none" }));
    expect(result).toEqual({ status: "error", message: "Your role can see this account but not change it. Ask an owner." });
  });
});
