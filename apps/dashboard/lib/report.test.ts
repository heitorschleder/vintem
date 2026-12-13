import { describe, expect, it } from "vitest";
import { countTick, dayLabel, declineReasonLabel, reportFigures, sampleOverlap } from "./report";
import type { PaymentReport } from "./types";

const report: PaymentReport = {
  from: "2026-12-01T03:00:00Z",
  to: "2026-12-03T03:00:00Z",
  timeZone: "America/Sao_Paulo",
  currency: "BRL",
  days: [
    { date: "2026-12-01", paymentCount: 3, volumeMinor: 1000, refundedMinor: 0 },
    { date: "2026-12-02", paymentCount: 2, volumeMinor: 2500, refundedMinor: 300 },
  ],
  methods: [
    { method: "PIX", paymentCount: 1, volumeMinor: 700 },
    { method: "CARD", paymentCount: 4, volumeMinor: 2800 },
  ],
  cards: { approved: 3, declined: 1, declineReasons: [{ reason: "insufficient_funds", count: 1 }] },
  refunds: { count: 1, amountMinor: 300 },
};

describe("reportFigures", () => {
  it("sums the days and reads the approval rate", () => {
    expect(reportFigures(report)).toEqual({
      received: 3500,
      payments: 5,
      approval: 75,
      cardsSeen: 4,
      refunded: 300,
      refunds: 1,
      empty: false,
    });
  });

  it("is empty when nothing was created and no money moved", () => {
    const quiet = {
      ...report,
      days: report.days.map((d) => ({ ...d, paymentCount: 0, volumeMinor: 0, refundedMinor: 0 })),
      cards: { approved: 0, declined: 0, declineReasons: [] },
      refunds: { count: 0, amountMinor: 0 },
    };
    expect(reportFigures(quiet)).toMatchObject({ empty: true, approval: null });
  });

  it("is not empty when only a capture of an older payment happened", () => {
    const capturedOnly = {
      ...report,
      days: [{ date: "2026-12-01", paymentCount: 0, volumeMinor: 900, refundedMinor: 0 }],
    };
    expect(reportFigures(capturedOnly).empty).toBe(false);
  });
});

describe("declineReasonLabel", () => {
  it("names the sandbox processor's reasons", () => {
    expect(declineReasonLabel("insufficient_funds")).toBe("Insufficient funds");
    expect(declineReasonLabel("do_not_honor")).toBe("Do not honor");
    expect(declineReasonLabel("expired_card")).toBe("Expired card");
    expect(declineReasonLabel("risk_declined")).toBe("Blocked by risk rules");
    expect(declineReasonLabel("unknown")).toBe("No reason given");
    expect(declineReasonLabel("card_velocity_exceeded")).toBe("Card velocity exceeded");
  });
});

describe("dayLabel", () => {
  it("reads as day and short month", () => {
    expect(dayLabel("2026-12-01")).toBe("1 Dec");
    expect(dayLabel("2027-01-15")).toBe("15 Jan");
  });
});

describe("sampleOverlap", () => {
  const sample = { firstDay: "2026-10-01", lastDay: "2026-12-12", seed: 42 };

  it("is true when the range shares a day with the sample window", () => {
    expect(sampleOverlap({ from: "2026-12-01", to: "2026-12-13" }, sample)).toBe(true);
    expect(sampleOverlap({ from: "2026-09-01", to: "2026-10-01" }, sample)).toBe(true);
    expect(sampleOverlap({ from: "2026-12-12", to: "2026-12-12" }, sample)).toBe(true);
  });

  it("is false outside the window or without sample data", () => {
    expect(sampleOverlap({ from: "2026-12-13", to: "2026-12-20" }, sample)).toBe(false);
    expect(sampleOverlap({ from: "2026-08-01", to: "2026-09-30" }, sample)).toBe(false);
    expect(sampleOverlap({ from: "2026-12-01", to: "2026-12-13" }, null)).toBe(false);
    expect(sampleOverlap({ from: "2026-12-01", to: "2026-12-13" }, undefined)).toBe(false);
  });
});

describe("countTick", () => {
  it("labels whole numbers only, so a small count axis has no 0.5 ticks", () => {
    expect(countTick(0)).toBe("0");
    expect(countTick(2)).toBe("2");
    expect(countTick(0.5)).toBe("");
    expect(countTick(1500)).toBe("1.500");
  });
});
