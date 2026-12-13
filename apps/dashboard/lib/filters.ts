import { addDays, isDate, rangeInstants } from "./range";
import { startOfDay } from "./summary";
import type { PaymentMethod, PaymentStatus } from "./types";

/** Filters of the payments list, as the address carries them: local dates (both included), method, status. */
export interface PaymentFilters {
  from?: string;
  to?: string;
  method?: PaymentMethod;
  status?: PaymentStatus;
}

export const METHODS: readonly PaymentMethod[] = ["PIX", "CARD"];

export const STATUSES: readonly PaymentStatus[] = [
  "PENDING",
  "PAID",
  "EXPIRED",
  "AUTHORIZED",
  "CAPTURED",
  "DECLINED",
  "VOIDED",
  "PARTIALLY_REFUNDED",
  "REFUNDED",
];

const ORDER = ["from", "to", "method", "status"] as const;

/**
 * {@code problem} explains what was dropped; {@code invalid} is set when a value was unknown (rather than a
 * reversed range), so the export can refuse instead of quietly exporting something else.
 */
export function parseFilters(params: Partial<Record<(typeof ORDER)[number], string>>): {
  filters: PaymentFilters;
  problem: string | null;
  invalid: boolean;
} {
  const filters: PaymentFilters = {};
  let invalid = false;
  for (const key of ["from", "to"] as const) {
    const value = params[key];
    if (!value) continue;
    if (isDate(value)) filters[key] = value;
    else invalid = true;
  }
  let reversed = false;
  if (filters.from && filters.to && filters.to < filters.from) {
    delete filters.from;
    delete filters.to;
    reversed = true;
  }
  if (params.method) {
    if ((METHODS as readonly string[]).includes(params.method)) filters.method = params.method as PaymentMethod;
    else invalid = true;
  }
  if (params.status) {
    if ((STATUSES as readonly string[]).includes(params.status)) filters.status = params.status as PaymentStatus;
    else invalid = true;
  }
  if (reversed) return { filters, problem: "The end date is before the start date.", invalid };
  return { filters, problem: invalid ? "Some filters in the address were not valid and were left out." : null, invalid };
}

export function hasFilters(filters: PaymentFilters): boolean {
  return ORDER.some((key) => filters[key] !== undefined);
}

/** The payments API's parameters: dates become the instants of local midnight, the end day included. */
export function apiQuery(filters: PaymentFilters, timeZone: string): URLSearchParams {
  const query = new URLSearchParams();
  if (filters.from && filters.to) {
    const { from, to } = rangeInstants({ from: filters.from, to: filters.to }, timeZone);
    query.set("from", from.toISOString());
    query.set("to", to.toISOString());
  } else if (filters.from) {
    query.set("from", startOfDay(filters.from, timeZone).toISOString());
  } else if (filters.to) {
    query.set("to", startOfDay(addDays(filters.to, 1), timeZone).toISOString());
  }
  if (filters.method) query.set("method", filters.method);
  if (filters.status) query.set("status", filters.status);
  return query;
}

/** The filters as a dashboard query string, for links that must keep them (pager, export). */
export function filterSearch(filters: PaymentFilters): string {
  const query = new URLSearchParams();
  for (const key of ORDER) {
    const value = filters[key];
    if (value) query.set(key, value);
  }
  return query.toString();
}
