import type { IconComponent, Tone } from "@heitorschleder/trama";
import { CircleCheck, Clock, TimerOff } from "lucide-react";
import type { PaymentLinkStatus, PublicPaymentLink } from "./types";

const HOUR_MS = 3_600_000;

/** How long a new link stays payable. The API accepts any expiry up to a year; these cover the usual cases. */
export const EXPIRY_PRESETS = [
  { value: "none", label: "Never", ms: null },
  { value: "1h", label: "In 1 hour", ms: HOUR_MS },
  { value: "24h", label: "In 24 hours", ms: 24 * HOUR_MS },
  { value: "7d", label: "In 7 days", ms: 7 * 24 * HOUR_MS },
  { value: "30d", label: "In 30 days", ms: 30 * 24 * HOUR_MS },
] as const;

/** The ISO instant the preset ends at, null for "never", undefined for a value no preset has. */
export function expiresAtFor(preset: string, now: Date): string | null | undefined {
  const found = EXPIRY_PRESETS.find((p) => p.value === preset);
  if (!found) return undefined;
  return found.ms === null ? null : new Date(now.getTime() + found.ms).toISOString();
}

const STATUS: Record<PaymentLinkStatus, { label: string; tone: Tone; icon: IconComponent }> = {
  OPEN: { label: "Open", tone: "info", icon: Clock },
  PAID: { label: "Paid", tone: "success", icon: CircleCheck },
  EXPIRED: { label: "Expired", tone: "neutral", icon: TimerOff },
};

export function linkStatus(status: PaymentLinkStatus): { label: string; tone: Tone; icon: IconComponent } {
  return STATUS[status];
}

/** What the pay page shows: the payment forms only while the link is OPEN and nobody's payment is being posted. */
export function linkState(link: Pick<PublicPaymentLink, "status" | "processing">): "payable" | "processing" | "paid" | "expired" {
  if (link.status === "PAID") return "paid";
  if (link.status === "EXPIRED") return "expired";
  return link.processing ? "processing" : "payable";
}
