import { approvalRate } from "./summary";
import type { PaymentReport } from "./types";

export interface ReportFigures {
  /** Card captures and Pix settlements, in minor units. */
  received: number;
  payments: number;
  /** Whole percent of card payments approved; null without card payments. */
  approval: number | null;
  cardsSeen: number;
  refunded: number;
  refunds: number;
  /** Nothing was created and no money moved in the range. */
  empty: boolean;
}

export function reportFigures(report: PaymentReport): ReportFigures {
  const received = report.days.reduce((sum, day) => sum + day.volumeMinor, 0);
  const payments = report.days.reduce((sum, day) => sum + day.paymentCount, 0);
  const { approved, declined } = report.cards;
  return {
    received,
    payments,
    approval: approvalRate(approved, declined),
    cardsSeen: approved + declined,
    refunded: report.refunds.amountMinor,
    refunds: report.refunds.count,
    empty: payments === 0 && received === 0 && report.refunds.count === 0,
  };
}

const REASONS: Record<string, string> = {
  insufficient_funds: "Insufficient funds",
  do_not_honor: "Do not honor",
  expired_card: "Expired card",
  risk_declined: "Blocked by risk rules",
  unknown: "No reason given",
};

/** What a decline reason code means to a person; codes the dashboard does not know read as words. */
export function declineReasonLabel(reason: string): string {
  const known = REASONS[reason];
  if (known) return known;
  const words = reason.replaceAll("_", " ");
  return words.charAt(0).toUpperCase() + words.slice(1);
}

const DAY = new Intl.DateTimeFormat("en-GB", { timeZone: "UTC", day: "numeric", month: "short" });

/** "1 Dec" for 2026-12-01. The date is already local, so it is formatted as UTC to avoid a shift. */
export function dayLabel(date: string): string {
  return DAY.format(new Date(`${date}T00:00:00Z`));
}
