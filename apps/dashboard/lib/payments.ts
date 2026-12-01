import type { IconComponent, Tone } from "@heitorschleder/trama";
import { Ban, Clock, ShieldCheck, TimerOff, Undo2 } from "lucide-react";
import type { Payment, PaymentStatus } from "./types";

export type PaymentAction = "capture" | "void" | "refund";

const REFUNDABLE: ReadonlySet<PaymentStatus> = new Set(["CAPTURED", "PAID", "PARTIALLY_REFUNDED"]);

/** Label, tone and, where the tone's icon would say less than the status, an icon of its own. */
const STATUS: Record<PaymentStatus, { label: string; tone: Tone; icon?: IconComponent }> = {
  PENDING: { label: "Awaiting payment", tone: "info", icon: Clock },
  AUTHORIZED: { label: "Authorized", tone: "info", icon: ShieldCheck },
  CAPTURED: { label: "Captured", tone: "success" },
  PAID: { label: "Paid", tone: "success" },
  PARTIALLY_REFUNDED: { label: "Partially refunded", tone: "warning", icon: Undo2 },
  REFUNDED: { label: "Refunded", tone: "neutral", icon: Undo2 },
  VOIDED: { label: "Voided", tone: "neutral", icon: Ban },
  DECLINED: { label: "Declined", tone: "danger" },
  EXPIRED: { label: "Expired", tone: "neutral", icon: TimerOff },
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

/** The status's own icon for StatusBadge, or undefined to use the tone's. */
export function statusIcon(status: PaymentStatus): IconComponent | undefined {
  return STATUS[status].icon;
}
