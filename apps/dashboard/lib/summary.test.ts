import { describe, expect, it } from "vitest";
import { ApiError } from "./payments-client";
import { orNull, startOfToday, summaryFigures } from "./summary";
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

  it("returns the value when the call succeeds", async () => {
    await expect(orNull(() => Promise.resolve(base))).resolves.toBe(base);
  });
});
