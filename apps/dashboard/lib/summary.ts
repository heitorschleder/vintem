import { formatMinor } from "@heitorschleder/trama";
import { ApiError } from "./payments-client";
import type { PaymentSummary } from "./types";

/** Midnight at the start of `now`'s calendar day in `timeZone`, as an instant. */
export function startOfToday(now: Date, timeZone: string): Date {
  const parts = Object.fromEntries(
    new Intl.DateTimeFormat("en-US", { timeZone, year: "numeric", month: "numeric", day: "numeric" })
      .formatToParts(now)
      .map((part) => [part.type, part.value]),
  );
  return zonedMidnight(Number(parts.year), Number(parts.month), Number(parts.day), timeZone);
}

/** Midnight at the start of `date` (YYYY-MM-DD) in `timeZone`, as an instant. */
export function startOfDay(date: string, timeZone: string): Date {
  const [year, month, day] = dateParts(date);
  return zonedMidnight(year, month, day, timeZone);
}

/** Year, month (1–12) and day of a YYYY-MM-DD date. */
export function dateParts(date: string): [number, number, number] {
  const [year = Number.NaN, month = Number.NaN, day = Number.NaN] = date.split("-").map(Number);
  return [year, month, day];
}

function zonedMidnight(year: number, month: number, day: number, timeZone: string): Date {
  const midnightAsUtc = Date.UTC(year, month - 1, day);
  // Shift by the zone's offset at that moment; check again in case the offset changed (DST) in between.
  let instant = midnightAsUtc - offsetMs(new Date(midnightAsUtc), timeZone);
  instant = midnightAsUtc - offsetMs(new Date(instant), timeZone);
  return new Date(instant);
}

function offsetMs(at: Date, timeZone: string): number {
  const parts = Object.fromEntries(
    new Intl.DateTimeFormat("en-US", {
      timeZone,
      hourCycle: "h23",
      year: "numeric",
      month: "numeric",
      day: "numeric",
      hour: "numeric",
      minute: "numeric",
      second: "numeric",
    })
      .formatToParts(at)
      .map((part) => [part.type, part.value]),
  );
  const wall = Date.UTC(
    Number(parts.year),
    Number(parts.month) - 1,
    Number(parts.day),
    Number(parts.hour),
    Number(parts.minute),
    Number(parts.second),
  );
  return wall - Math.floor(at.getTime() / 1000) * 1000;
}

export interface SummaryFigures {
  volume: string;
  approval: { value: string; note: string };
  refunds: { value: string; note: string };
}

/**
 * Approved card payments as a whole percent, rounded half up in integers, but never 100% while a card
 * was declined or 0% while one was approved. Null without card payments.
 */
export function approvalRate(approved: number, declined: number): number | null {
  const cards = approved + declined;
  if (cards === 0) return null;
  const rounded = Math.floor((approved * 200 + cards) / (cards * 2));
  return Math.min(Math.max(rounded, approved > 0 ? 1 : 0), declined > 0 ? 99 : 100);
}

/** The summary row's text. */
export function summaryFigures(summary: PaymentSummary): SummaryFigures {
  const cards = summary.cardApproved + summary.cardDeclined;
  const rate = approvalRate(summary.cardApproved, summary.cardDeclined);
  return {
    volume: formatMinor(summary.volumeMinor, summary.currency),
    approval:
      rate === null
        ? { value: "—", note: "No card payments today" }
        : { value: `${rate}%`, note: `${summary.cardApproved} of ${cards} card payments` },
    refunds: {
      value: formatMinor(summary.refundedMinor, summary.currency),
      note:
        summary.refundCount === 0 ? "No refunds today" : `${summary.refundCount} ${summary.refundCount === 1 ? "refund" : "refunds"}`,
    },
  };
}

/**
 * Runs a payments call that is not the point of the page: a failed call gives null, so the page can
 * say so and still show the rest. Anything else (the sign-out redirect after a rejected key) goes through.
 */
export async function orNull<T>(load: () => Promise<T>): Promise<T | null> {
  try {
    return await load();
  } catch (error) {
    if (error instanceof ApiError) {
      console.error(`[dashboard] optional payments call failed: ${error.message}`);
      return null;
    }
    throw error;
  }
}
