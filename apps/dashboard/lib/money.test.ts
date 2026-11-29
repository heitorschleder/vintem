import { describe, expect, it } from "vitest";
import { formatMinor, parseAmount } from "./money";

describe("formatMinor", () => {
  it.each([
    [4590, "R$ 45,90"],
    [0, "R$ 0,00"],
    [5, "R$ 0,05"],
    [-2000, "-R$ 20,00"],
    [100000, "R$ 1.000,00"],
    [123456789, "R$ 1.234.567,89"],
  ])("formats %i as %s", (minor, expected) => {
    expect(formatMinor(minor, "BRL")).toBe(expected);
  });

  it("prefixes unknown currencies with their code", () => {
    expect(formatMinor(1050, "USD")).toBe("USD 10,50");
  });
});

describe("parseAmount", () => {
  it.each([
    ["20", 2000],
    ["20,5", 2050],
    ["20,50", 2050],
    ["20.50", 2050],
    ["1.234,56", 123456],
    ["1234.56", 123456],
    ["1.234", 123400],
    ["1.234.567,89", 123456789],
    ["R$ 45,90", 4590],
    ["  0,01 ", 1],
  ])("parses %s as %i", (input, minor) => {
    expect(parseAmount(input)).toEqual({ ok: true, minor });
  });

  it.each(["", "   ", "0", "0,00", "-5", "abc", "12,345", "1,2,3", "20,505", "1.23.4", "R$", "1e3", "9999999999999999"])(
    "rejects %j",
    (input) => {
      const result = parseAmount(input);
      expect(result.ok).toBe(false);
      if (!result.ok) expect(result.error.length).toBeGreaterThan(0);
    },
  );
});
