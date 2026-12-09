import { describe, expect, it, vi } from "vitest";
import { ApiError } from "./payments-client";
import { approvalRate, orNull, startOfDay, startOfToday, summaryFigures } from "./summary";
import type { PaymentSummary } from "./types";

const base: PaymentSummary = {
  from: "2026-11-30T03:00:00Z",
  to: "2026-11-30T15:00:00Z",
  currency: "BRL",
  paymentCount: 0,
  cardApproved: 0,
  cardDeclined: 0,
  volumeMinor: 0,
  refundedMinor: 0,
  refundCount: 0,
};

describe("startOfToday", () => {
  it("is midnight of the merchant's day, not UTC's", () => {
    expect(startOfToday(new Date("2026-11-30T01:30:00Z"), "America/Sao_Paulo").toISOString()).toBe("2026-11-29T03:00:00.000Z");
    expect(startOfToday(new Date("2026-11-30T12:00:00Z"), "America/Sao_Paulo").toISOString()).toBe("2026-11-30T03:00:00.000Z");
  });

  it("works for zones ahead of UTC", () => {
    expect(startOfToday(new Date("2026-11-30T20:00:00Z"), "Asia/Tokyo").toISOString()).toBe("2026-11-30T15:00:00.000Z");
  });
});

describe("summaryFigures", () => {
  it("shows volume, approval rate and refunds", () => {
    const figures = summaryFigures({ ...base, volumeMinor: 123456, cardApproved: 3, cardDeclined: 1, refundedMinor: 1500, refundCount: 2 });
    expect(figures.volume).toBe("R$ 1.234,56");
    expect(figures.approval).toEqual({ value: "75%", note: "3 of 4 card payments" });
    expect(figures.refunds).toEqual({ value: "R$ 15,00", note: "2 refunds" });
  });

  it("has no rate when no card payment was made", () => {
    expect(summaryFigures(base).approval).toEqual({ value: "—", note: "No card payments today" });
  });

  it("rounds the rate half up to a whole percent", () => {
    expect(summaryFigures({ ...base, cardApproved: 2, cardDeclined: 1 }).approval.value).toBe("67%");
    expect(summaryFigures({ ...base, cardApproved: 1, cardDeclined: 7 }).approval.value).toBe("13%");
  });

  it("never rounds to 100% while a card was declined, or to 0% while one was approved", () => {
    expect(summaryFigures({ ...base, cardApproved: 199, cardDeclined: 1 }).approval.value).toBe("99%");
    expect(summaryFigures({ ...base, cardApproved: 1, cardDeclined: 299 }).approval.value).toBe("1%");
    expect(summaryFigures({ ...base, cardApproved: 5, cardDeclined: 0 }).approval.value).toBe("100%");
    expect(summaryFigures({ ...base, cardApproved: 0, cardDeclined: 5 }).approval.value).toBe("0%");
  });

  it("says refund in the singular for one", () => {
    expect(summaryFigures({ ...base, refundedMinor: 100, refundCount: 1 }).refunds.note).toBe("1 refund");
    expect(summaryFigures(base).refunds.note).toBe("No refunds today");
  });
});

describe("orNull", () => {
  it("turns a failed payments call into null so the page still renders", async () => {
    await expect(orNull(() => Promise.reject(new ApiError(503, "unavailable", "")))).resolves.toBeNull();
    await expect(orNull(() => Promise.reject(new ApiError(0, "unavailable", "connect ECONNREFUSED")))).resolves.toBeNull();
  });

  it("lets other errors through, such as the redirect that ends a rejected session", async () => {
    const redirect = Object.assign(new Error("NEXT_REDIRECT"), { digest: "NEXT_REDIRECT;replace;/login;307;" });
    await expect(orNull(() => Promise.reject(redirect))).rejects.toBe(redirect);
  });

  it("logs the failure so a broken endpoint shows up in the server logs", async () => {
    const log = vi.spyOn(console, "error").mockImplementation(() => {});
    await orNull(() => Promise.reject(new ApiError(500, "unknown", "")));
    expect(log).toHaveBeenCalledTimes(1);
    expect(String(log.mock.calls[0]?.join(" "))).toContain("500");
    log.mockRestore();
  });

  it("returns the value when the call succeeds", async () => {
    await expect(orNull(() => Promise.resolve(base))).resolves.toBe(base);
  });
});

describe("startOfDay", () => {
  it("is midnight of that date in the zone", () => {
    expect(startOfDay("2026-12-01", "America/Sao_Paulo").toISOString()).toBe("2026-12-01T03:00:00.000Z");
    expect(startOfDay("2026-12-01", "Asia/Tokyo").toISOString()).toBe("2026-11-30T15:00:00.000Z");
  });
});

describe("approvalRate", () => {
  it("rounds half up and keeps the extremes honest", () => {
    expect(approvalRate(0, 0)).toBeNull();
    expect(approvalRate(3, 1)).toBe(75);
    expect(approvalRate(1, 2)).toBe(33);
    expect(approvalRate(199, 1)).toBe(99);
    expect(approvalRate(1, 199)).toBe(1);
    expect(approvalRate(5, 0)).toBe(100);
  });
});
