import { dateParts, startOfDay } from "./summary";

/** Local calendar dates (YYYY-MM-DD), both days included. */
export interface DateRange {
  from: string;
  to: string;
}

export const MAX_RANGE_DAYS = 92;
export const DEFAULT_RANGE_DAYS = 30;
export const PRESETS = [7, 30, 90] as const;

const DATE = /^\d{4}-\d{2}-\d{2}$/;
const DAY_MS = 86_400_000;

/** A real calendar date in YYYY-MM-DD form (2026-02-30 is not). */
export function isDate(value: string): boolean {
  if (!DATE.test(value)) return false;
  const [year, month, day] = dateParts(value);
  const date = new Date(Date.UTC(year, month - 1, day));
  return date.getUTCFullYear() === year && date.getUTCMonth() === month - 1 && date.getUTCDate() === day;
}

/** Today's date in `timeZone`. */
export function todayIn(now: Date, timeZone: string): string {
  // en-CA formats as YYYY-MM-DD.
  return new Intl.DateTimeFormat("en-CA", { timeZone, year: "numeric", month: "2-digit", day: "2-digit" }).format(now);
}

export function addDays(date: string, days: number): string {
  const [year, month, day] = dateParts(date);
  return new Date(Date.UTC(year, month - 1, day) + days * DAY_MS).toISOString().slice(0, 10);
}

/** Days from `from` to `to`, both included. */
export function daysIn(range: DateRange): number {
  return Math.round((Date.parse(range.to) - Date.parse(range.from)) / DAY_MS) + 1;
}

/** The `days` days that end today. */
export function presetRange(days: number, today: string): DateRange {
  return { from: addDays(today, -(days - 1)), to: today };
}

/**
 * The range in the address, or the last 30 days. A hand-edited address that does not make sense falls
 * back to the default and says why, rather than failing the page.
 */
export function parseRange(
  params: { from?: string; to?: string },
  today: string,
  maxDays = MAX_RANGE_DAYS,
): { range: DateRange; problem: string | null } {
  const fallback = presetRange(DEFAULT_RANGE_DAYS, today);
  const from = params.from || fallback.from;
  const to = params.to || fallback.to;
  if (!isDate(from) || !isDate(to)) return { range: fallback, problem: "Dates must look like 2026-12-31." };
  if (to < from) return { range: fallback, problem: "The end date is before the start date." };
  if (daysIn({ from, to }) > maxDays) return { range: fallback, problem: `Pick at most ${maxDays} days.` };
  return { range: { from, to }, problem: null };
}

/** The instants the API filters on: the first day's midnight to the midnight after the last day. */
export function rangeInstants(range: DateRange, timeZone: string): { from: Date; to: Date } {
  return { from: startOfDay(range.from, timeZone), to: startOfDay(addDays(range.to, 1), timeZone) };
}
