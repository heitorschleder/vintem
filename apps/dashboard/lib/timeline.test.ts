import { describe, expect, it } from "vitest";
import { formatDateTime } from "./dates";
import { paymentTimeline } from "./timeline";
import type { Payment, PaymentOperation } from "./types";

function card(overrides: Partial<Payment> = {}): Payment {
  return {
    id: "p1",
    method: "CARD",
    status: "AUTHORIZED",
    merchantId: "m1",
    amountMinor: 12000,
    currency: "BRL",
    capturedMinor: 0,
    refundedMinor: 0,
    description: "Order 1002",
    declineReason: null,
    risk: null,
    card: { last4: "1111" },
    pix: null,
    createdAt: "2026-11-29T17:00:00Z",
    updatedAt: "2026-11-29T17:00:00Z",
    ...overrides,
  };
}

function pix(overrides: Partial<Payment> = {}): Payment {
  return card({
    method: "PIX",
    status: "PENDING",
    card: null,
    pix: { txid: "tx1", copyPaste: "000201…", expiresAt: "2026-11-29T17:15:00Z" },
    ...overrides,
  });
}

function op(type: PaymentOperation["type"], amountMinor: number, overrides: Partial<PaymentOperation> = {}): PaymentOperation {
  return {
    id: `${type}-${amountMinor}`,
    type,
    amountMinor,
    status: "SUCCEEDED",
    failureReason: null,
    createdAt: "2026-11-29T17:01:00Z",
    completedAt: "2026-11-29T17:01:01Z",
    ...overrides,
  };
}

const labels = (payment: Payment, operations: PaymentOperation[] = []) => paymentTimeline(payment, operations).map((s) => s.label);

describe("paymentTimeline", () => {
  it("follows a card from authorization to refund", () => {
    const steps = paymentTimeline(card({ status: "PARTIALLY_REFUNDED", capturedMinor: 12000, refundedMinor: 1000 }), [
      op("CAPTURE", 12000),
      op("REFUND", 1000, { createdAt: "2026-11-29T18:00:00Z", completedAt: "2026-11-29T18:00:01Z" }),
    ]);
    expect(steps.map((s) => s.label)).toEqual(["Card payment created", "Authorized", "Captured R$ 120,00", "Refunded R$ 10,00"]);
    expect(steps.map((s) => s.state)).toEqual(["done", "done", "done", "done"]);
    expect(steps.map((s) => s.icon)).toEqual(["created", "authorized", "captured", "refunded"]);
    expect(steps[3]!.at).toBe("2026-11-29T18:00:01Z");
  });

  it("shows a declined card with its reason", () => {
    const steps = paymentTimeline(card({ status: "DECLINED", declineReason: "insufficient_funds" }), []);
    expect(steps.map((s) => s.label)).toEqual(["Card payment created", "Declined"]);
    expect(steps[1]).toMatchObject({ state: "failed", detail: "insufficient_funds", icon: "declined", at: "2026-11-29T17:00:00Z" });
  });

  it("ends a voided authorization at its last update", () => {
    const steps = paymentTimeline(card({ status: "VOIDED", updatedAt: "2026-11-29T17:30:00Z" }), []);
    expect(steps.at(-1)).toMatchObject({ label: "Authorization voided", at: "2026-11-29T17:30:00Z", icon: "voided", state: "done" });
  });

  it("waits for a pending Pix charge until it expires", () => {
    const steps = paymentTimeline(pix(), []);
    expect(steps.map((s) => s.label)).toEqual(["Pix charge created", "Waiting for payment"]);
    expect(steps[1]).toMatchObject({ state: "pending", at: null, icon: "waiting", detail: `Expires ${formatDateTime("2026-11-29T17:15:00Z")}` });
  });

  it("ends an expired Pix charge at its expiry", () => {
    expect(paymentTimeline(pix({ status: "EXPIRED" }), []).at(-1)).toMatchObject({
      label: "Expired",
      at: "2026-11-29T17:15:00Z",
      icon: "expired",
    });
  });

  it("marks a Pix charge paid", () => {
    expect(labels(pix({ status: "PAID", capturedMinor: 12000 }), [op("PIX_SETTLEMENT", 12000)])).toEqual(["Pix charge created", "Paid R$ 120,00"]);
  });

  it("shows operations still in progress last, and failed ones with their reason", () => {
    const steps = paymentTimeline(card({ status: "CAPTURED", capturedMinor: 12000 }), [
      op("CAPTURE", 12000),
      op("REFUND", 500, { status: "PENDING", completedAt: null }),
      op("REFUND", 300, { status: "FAILED", failureReason: "ledger rejected the posting", completedAt: "2026-11-29T17:02:00Z" }),
    ]);
    expect(steps.map((s) => s.label)).toEqual([
      "Card payment created",
      "Authorized",
      "Captured R$ 120,00",
      "Refund of R$ 3,00 failed",
      "Refund of R$ 5,00 in progress",
    ]);
    expect(steps[3]).toMatchObject({ state: "failed", detail: "ledger rejected the posting" });
    expect(steps[4]).toMatchObject({ state: "pending", at: "2026-11-29T17:01:00Z", icon: "waiting" });
  });
});
