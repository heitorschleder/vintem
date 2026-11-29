import type { Payment, PaymentStatus } from "./types";

export type PaymentAction = "capture" | "void" | "refund";
export type Tone = "success" | "warning" | "danger" | "info" | "neutral";

const REFUNDABLE: ReadonlySet<PaymentStatus> = new Set(["CAPTURED", "PAID", "PARTIALLY_REFUNDED"]);

const STATUS: Record<PaymentStatus, { label: string; tone: Tone }> = {
  PENDING: { label: "Awaiting payment", tone: "info" },
  AUTHORIZED: { label: "Authorized", tone: "info" },
  CAPTURED: { label: "Captured", tone: "success" },
  PAID: { label: "Paid", tone: "success" },
  PARTIALLY_REFUNDED: { label: "Partially refunded", tone: "warning" },
  REFUNDED: { label: "Refunded", tone: "neutral" },
  VOIDED: { label: "Voided", tone: "neutral" },
  DECLINED: { label: "Declined", tone: "danger" },
  EXPIRED: { label: "Expired", tone: "neutral" },
};

/** What is left to refund: the captured (or paid) amount minus earlier refunds. */
export function refundableMinor(payment: Payment): number {
  return REFUNDABLE.has(payment.status) ? payment.capturedMinor - payment.refundedMinor : 0;
}

/** The operations the payments API accepts for this payment right now. */
export function availableActions(payment: Payment): PaymentAction[] {
  if (payment.status === "AUTHORIZED") return ["capture", "void"];
  return refundableMinor(payment) > 0 ? ["refund"] : [];
}

export function methodLabel(payment: Payment): string {
  return payment.method === "CARD" ? `Card •••• ${payment.card?.last4 ?? "????"}` : "Pix";
}

export function statusLabel(status: PaymentStatus): string {
  return STATUS[status].label;
}

export function statusTone(status: PaymentStatus): Tone {
  return STATUS[status].tone;
}
