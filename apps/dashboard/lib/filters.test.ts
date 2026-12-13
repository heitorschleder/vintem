import { describe, expect, it } from "vitest";
import { apiQuery, filterSearch, parseFilters } from "./filters";

describe("parseFilters", () => {
  it("is empty without parameters", () => {
    expect(parseFilters({})).toEqual({ filters: {}, problem: null, invalid: false });
  });

  it("keeps known methods, statuses and dates", () => {
    expect(parseFilters({ from: "2026-12-01", to: "2026-12-07", method: "PIX", status: "EXPIRED" }).filters).toEqual({
      from: "2026-12-01",
      to: "2026-12-07",
      method: "PIX",
      status: "EXPIRED",
    });
  });

  it("drops what it does not understand and says so", () => {
    expect(parseFilters({ method: "BOLETO", status: "CAPTURED" })).toEqual({
      filters: { status: "CAPTURED" },
      problem: "Some filters in the address were not valid and were left out.",
      invalid: true,
    });
    expect(parseFilters({ from: "2026-12-07", to: "2026-12-01", method: "PIX", status: "PAID" })).toEqual({
      filters: { method: "PIX", status: "PAID" },
      problem: "The end date is before the start date.",
      invalid: false,
    });
  });

  it("ignores empty form fields", () => {
    expect(parseFilters({ from: "", method: "", status: "" })).toEqual({ filters: {}, problem: null, invalid: false });
  });
});

describe("apiQuery", () => {
  it("turns local dates into the instants the API filters on, the end day included", () => {
    const query = apiQuery({ from: "2026-12-01", to: "2026-12-07", method: "CARD" }, "America/Sao_Paulo");
    expect(query.get("from")).toBe("2026-12-01T03:00:00.000Z");
    expect(query.get("to")).toBe("2026-12-08T03:00:00.000Z");
    expect(query.get("method")).toBe("CARD");
    expect(query.has("status")).toBe(false);
  });
});

describe("filterSearch", () => {
  it("keeps the filters in links, in a stable order", () => {
    expect(filterSearch({ status: "REFUNDED", from: "2026-12-01" })).toBe("from=2026-12-01&status=REFUNDED");
    expect(filterSearch({})).toBe("");
  });
});
