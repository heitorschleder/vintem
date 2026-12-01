import { formatMinor } from "@heitorschleder/trama";
import { formatDateTime } from "./dates";
import type { OperationType, Payment, PaymentOperation } from "./types";

export type TimelineIcon = "created" | "authorized" | "declined" | "captured" | "paid" | "refunded" | "voided" | "expired" | "waiting";

export interface TimelineStep {
  key: string;
  label: string;
  detail?: string;
  /** When it happened; null for a step that has not happened yet. */
  at: string | null;
  state: "done" | "failed" | "pending";
  icon: TimelineIcon;
}

const OPERATION: Record<OperationType, { done: string; noun: string; icon: TimelineIcon }> = {
  CAPTURE: { done: "Captured", noun: "Capture", icon: "captured" },
  PIX_SETTLEMENT: { done: "Paid", noun: "Payment", icon: "paid" },
  REFUND: { done: "Refunded", noun: "Refund", icon: "refunded" },
};

/**
 * What happened to a payment, oldest first, from the payment and its operations. Steps that are
 * still in progress come last. Card authorization is synchronous in Vintém, so it shares the
 * creation time; a void has no operation of its own and is dated by the payment's last update.
 */
export function paymentTimeline(payment: Payment, operations: PaymentOperation[]): TimelineStep[] {
  const money = (minor: number) => formatMinor(minor, payment.currency);
  const steps: TimelineStep[] = [
    {
      key: "created",
      label: payment.method === "CARD" ? "Card payment created" : "Pix charge created",
      at: payment.createdAt,
      state: "done",
      icon: "created",
    },
  ];

  if (payment.method === "CARD") {
    steps.push(
      payment.status === "DECLINED"
        ? { key: "declined", label: "Declined", detail: payment.declineReason ?? undefined, at: payment.createdAt, state: "failed", icon: "declined" }
        : { key: "authorized", label: "Authorized", at: payment.createdAt, state: "done", icon: "authorized" },
    );
  }

  for (const operation of operations) {
    const kind = OPERATION[operation.type];
    const amount = money(operation.amountMinor);
    if (operation.status === "SUCCEEDED") {
      steps.push({ key: operation.id, label: `${kind.done} ${amount}`, at: operation.completedAt ?? operation.createdAt, state: "done", icon: kind.icon });
    } else if (operation.status === "FAILED") {
      steps.push({
        key: operation.id,
        label: `${kind.noun} of ${amount} failed`,
        detail: operation.failureReason ?? undefined,
        at: operation.completedAt ?? operation.createdAt,
        state: "failed",
        icon: kind.icon,
      });
    } else {
      steps.push({ key: operation.id, label: `${kind.noun} of ${amount} in progress`, at: operation.createdAt, state: "pending", icon: "waiting" });
    }
  }

  if (payment.status === "VOIDED") {
    steps.push({ key: "voided", label: "Authorization voided", at: payment.updatedAt, state: "done", icon: "voided" });
  }
  if (payment.status === "EXPIRED" && payment.pix) {
    steps.push({ key: "expired", label: "Expired", at: payment.pix.expiresAt, state: "done", icon: "expired" });
  }
  if (payment.status === "PENDING" && payment.pix) {
    steps.push({
      key: "waiting",
      label: "Waiting for payment",
      detail: `Expires ${formatDateTime(payment.pix.expiresAt)}`,
      at: null,
      state: "pending",
      icon: "waiting",
    });
  }

  return [...steps.filter((s) => s.state !== "pending"), ...steps.filter((s) => s.state === "pending")];
}
