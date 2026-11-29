import { beforeEach, describe, expect, it, vi } from "vitest";
import { ApiError } from "@/lib/payments-client";
import type { Payment } from "@/lib/types";

const api = vi.fn();
vi.mock("@/lib/api", () => ({ api: (...args: unknown[]) => api(...args) }));
vi.mock("next/cache", () => ({ revalidatePath: vi.fn() }));

const { capturePayment, refundPayment, voidPayment } = await import("./actions");

const ID = "0278a047-e613-4ac1-bfcf-a6fed68fc81f";
const IDLE = { status: "idle" } as const;

const captured: Payment = {
  id: ID,
  method: "CARD",
  status: "PARTIALLY_REFUNDED",
  merchantId: "m1",
  amountMinor: 12000,
  currency: "BRL",
  capturedMinor: 12000,
  refundedMinor: 2000,
  description: "Order 1002",
  declineReason: null,
  risk: null,
  card: { last4: "1111" },
  pix: null,
  createdAt: "2026-11-29T17:00:00Z",
  updatedAt: "2026-11-29T17:00:00Z",
};

function form(fields: Record<string, string>): FormData {
  const data = new FormData();
  for (const [name, value] of Object.entries(fields)) data.set(name, value);
  return data;
}

beforeEach(() => { api.mockReset(); });

describe("refundPayment", () => {
  it("refund action forwards the form's idempotency key", async () => {
    api.mockResolvedValue({ ...captured, refundedMinor: 4000 });

    const result = await refundPayment(IDLE, form({ paymentId: ID, idempotencyKey: "form-abc", amount: "20,00" }));

    expect(api).toHaveBeenCalledWith(`/payments/${ID}/refunds`, {
      method: "POST",
      body: { amountMinor: 2000 },
      idempotencyKey: "form-abc",
    });
    expect(result).toEqual({ status: "done", message: "Refunded R$ 20,00." });
  });

  it("maps amount-exceeds-available to its message", async () => {
    api.mockImplementation(async () => {
      throw new ApiError(422, "amount-exceeds-available", "refund exceeds the captured amount");
    });

    const result = await refundPayment(IDLE, form({ paymentId: ID, idempotencyKey: "form-abc", amount: "100,01" }));

    expect(result).toEqual({ status: "error", message: "That is more than this payment has left to capture or refund." });
  });

  it("reports success when the API replays an earlier refund with the same key", async () => {
    api.mockResolvedValue({ ...captured, refundedMinor: 12000, status: "REFUNDED" });

    const first = await refundPayment(IDLE, form({ paymentId: ID, idempotencyKey: "form-abc", amount: "100" }));
    const second = await refundPayment(first, form({ paymentId: ID, idempotencyKey: "form-abc", amount: "100" }));

    expect(second).toEqual({ status: "done", message: "Refunded R$ 100,00." });
    expect(api).toHaveBeenCalledTimes(2);
    expect(api.mock.calls.every(([path]) => path === `/payments/${ID}/refunds`)).toBe(true);
  });

  it("rejects an unreadable amount without calling the API", async () => {
    const result = await refundPayment(IDLE, form({ paymentId: ID, idempotencyKey: "form-abc", amount: "12,345" }));

    expect(result.status).toBe("error");
    expect(api).not.toHaveBeenCalled();
  });

  it("maps insufficient-balance to its message", async () => {
    api.mockImplementation(async () => {
      throw new ApiError(422, "insufficient-balance", "wallet cannot cover");
    });

    const result = await refundPayment(IDLE, form({ paymentId: ID, idempotencyKey: "form-abc", amount: "10" }));

    expect(result).toEqual({
      status: "error",
      message: "Your balance does not cover this refund. Wait for new payments to settle, then try again.",
    });
  });
});

describe("capturePayment and voidPayment", () => {
  it("captures the full amount with the form's key", async () => {
    api.mockResolvedValue({ ...captured, status: "CAPTURED", refundedMinor: 0 });

    const result = await capturePayment(IDLE, form({ paymentId: ID, idempotencyKey: "form-cap" }));

    expect(api).toHaveBeenCalledWith(`/payments/${ID}/capture`, { method: "POST", idempotencyKey: "form-cap" });
    expect(result).toEqual({ status: "done", message: "Captured R$ 120,00." });
  });

  it("voids with the form's key", async () => {
    api.mockResolvedValue({ ...captured, status: "VOIDED", capturedMinor: 0, refundedMinor: 0 });

    const result = await voidPayment(IDLE, form({ paymentId: ID, idempotencyKey: "form-void" }));

    expect(api).toHaveBeenCalledWith(`/payments/${ID}/void`, { method: "POST", idempotencyKey: "form-void" });
    expect(result).toEqual({ status: "done", message: "Authorization voided. No money moved." });
  });

  it("refuses a form without an idempotency key", async () => {
    const result = await capturePayment(IDLE, form({ paymentId: ID }));

    expect(result.status).toBe("error");
    expect(api).not.toHaveBeenCalled();
  });
});
