import { describe, expect, it } from "vitest";
import { addDays, parseRange, presetRange, rangeInstants, todayIn } from "./range";

const TODAY = "2026-12-08";

describe("todayIn", () => {
  it("is the merchant's date, not UTC's", () => {
    expect(todayIn(new Date("2026-12-09T01:30:00Z"), "America/Sao_Paulo")).toBe("2026-12-08");
    expect(todayIn(new Date("2026-12-09T03:30:00Z"), "America/Sao_Paulo")).toBe("2026-12-09");
  });
});

describe("addDays", () => {
  it("crosses months and years", () => {
    expect(addDays("2026-12-31", 1)).toBe("2027-01-01");
    expect(addDays("2026-03-01", -1)).toBe("2026-02-28");
  });
});

describe("parseRange", () => {
  it("defaults to the last 30 days ending today", () => {
    expect(parseRange({}, TODAY)).toEqual({ range: { from: "2026-11-09", to: TODAY }, problem: null });
  });

  it("keeps a valid range, including a single day", () => {
    expect(parseRange({ from: "2026-12-01", to: "2026-12-07" }, TODAY).range).toEqual({ from: "2026-12-01", to: "2026-12-07" });
    expect(parseRange({ from: "2026-12-01", to: "2026-12-01" }, TODAY).problem).toBeNull();
  });

  it("fills a missing end from the default", () => {
    expect(parseRange({ from: "2026-12-01" }, TODAY).range).toEqual({ from: "2026-12-01", to: TODAY });
  });

  it("falls back to the default with a reason when the URL was edited by hand", () => {
    const fallback = { from: "2026-11-09", to: TODAY };
    expect(parseRange({ from: "2026-12-07", to: "2026-12-01" }, TODAY)).toEqual({
      range: fallback,
      problem: "The end date is before the start date.",
    });
    expect(parseRange({ from: "2025-01-01", to: "2026-02-04" }, TODAY)).toEqual({ range: fallback, problem: "Pick at most 92 days." });
    expect(parseRange({ from: "01/12/2026" }, TODAY)).toEqual({ range: fallback, problem: "Dates must look like 2026-12-31." });
    expect(parseRange({ from: "2026-02-30" }, TODAY).problem).toBe("Dates must look like 2026-12-31.");
  });

  it("allows exactly 92 days", () => {
    expect(parseRange({ from: "2026-09-08", to: TODAY }, TODAY).problem).toBeNull();
    expect(parseRange({ from: "2026-09-07", to: TODAY }, TODAY).problem).toBe("Pick at most 92 days.");
  });
});

describe("presetRange", () => {
  it("ends today and counts today", () => {
    expect(presetRange(7, TODAY)).toEqual({ from: "2026-12-02", to: TODAY });
  });
});

describe("rangeInstants", () => {
  it("runs from the first local midnight to the midnight after the last day", () => {
    const { from, to } = rangeInstants({ from: "2026-12-01", to: "2026-12-01" }, "America/Sao_Paulo");
    expect(from.toISOString()).toBe("2026-12-01T03:00:00.000Z");
    expect(to.toISOString()).toBe("2026-12-02T03:00:00.000Z");
  });
});
