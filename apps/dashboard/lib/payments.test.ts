import { Ban, Clock, TimerOff, Undo2 } from "lucide-react";
import { describe, expect, it } from "vitest";
import { availableActions, methodLabel, refundableMinor, statusIcon, statusLabel } from "./payments";
import type { Payment, PaymentStatus } from "./types";

function payment(overrides: Partial<Payment>): Payment {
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

describe("refundableMinor", () => {
  it.each<[PaymentStatus, number, number, number]>([
    ["CAPTURED", 12000, 0, 12000],
    ["PAID", 4590, 0, 4590],
    ["PARTIALLY_REFUNDED", 12000, 2000, 10000],
    ["REFUNDED", 12000, 12000, 0],
    ["AUTHORIZED", 0, 0, 0],
    ["VOIDED", 0, 0, 0],
    ["DECLINED", 0, 0, 0],
    ["PENDING", 0, 0, 0],
    ["EXPIRED", 0, 0, 0],
  ])("%s with %i captured and %i refunded leaves %i", (status, captured, refunded, expected) => {
    expect(refundableMinor(payment({ status, capturedMinor: captured, refundedMinor: refunded }))).toBe(expected);
  });
});

describe("availableActions", () => {
  it.each<[PaymentStatus, number, string[]]>([
    ["AUTHORIZED", 0, ["capture", "void"]],
    ["CAPTURED", 12000, ["refund"]],
    ["PAID", 4590, ["refund"]],
    ["PARTIALLY_REFUNDED", 12000, ["refund"]],
    ["REFUNDED", 12000, []],
    ["VOIDED", 0, []],
    ["DECLINED", 0, []],
    ["PENDING", 0, []],
    ["EXPIRED", 0, []],
  ])("%s allows %j", (status, captured, expected) => {
    const refunded = status === "REFUNDED" ? captured : status === "PARTIALLY_REFUNDED" ? 2000 : 0;
    expect(availableActions(payment({ status, capturedMinor: captured, refundedMinor: refunded }))).toEqual(expected);
  });
});

describe("methodLabel", () => {
  it("shows the card's last four digits", () => {
    expect(methodLabel(payment({}))).toBe("Card •••• 1111");
  });

  it("names Pix", () => {
    expect(
      methodLabel(payment({ method: "PIX", card: null, pix: { txid: "t", copyPaste: "c", expiresAt: "2026-11-29T18:00:00Z" } })),
    ).toBe("Pix");
  });
});

describe("statusLabel", () => {
  it.each<[PaymentStatus, string]>([
    ["PARTIALLY_REFUNDED", "Partially refunded"],
    ["AUTHORIZED", "Authorized"],
    ["PENDING", "Awaiting payment"],
  ])("%s reads %s", (status, label) => {
    expect(statusLabel(status)).toBe(label);
  });
});

describe("statusIcon", () => {
  it("gives refunds, voids and expiry their own icon instead of the tone's", () => {
    expect(statusIcon("PARTIALLY_REFUNDED")).toBe(Undo2);
    expect(statusIcon("REFUNDED")).toBe(Undo2);
    expect(statusIcon("VOIDED")).toBe(Ban);
    expect(statusIcon("EXPIRED")).toBe(TimerOff);
    expect(statusIcon("PENDING")).toBe(Clock);
  });

  it("leaves the tone's icon for plain outcomes", () => {
    expect(statusIcon("CAPTURED")).toBeUndefined();
    expect(statusIcon("DECLINED")).toBeUndefined();
  });
});
