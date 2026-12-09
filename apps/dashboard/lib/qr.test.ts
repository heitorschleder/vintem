import { describe, expect, it } from "vitest";
import { qrMatrix, qrPath } from "./qr";

const BR_CODE =
  "00020101021226800014br.gov.bcb.pix2558pix.example/qr/v2/cobv/1a2b3c4d5e6f7a8b9c0d1e2f3a4b5c6d52040000530398654054.905802BR5914VINTEM SANDBOX6009SAO PAULO62290525ABCDEFGHIJKLMNOPQRSTUVWXY6304ABCD";

describe("qrMatrix", () => {
  it("a short text fits a version 1 symbol (21 × 21)", () => {
    const matrix = qrMatrix("VINTEM");
    expect(matrix).toHaveLength(21);
    for (const row of matrix) expect(row).toHaveLength(21);
  });

  it("a BR Code gives a square symbol with the three finder patterns", () => {
    const matrix = qrMatrix(BR_CODE);
    const n = matrix.length;
    expect(n).toBeGreaterThan(21);
    for (const row of matrix) expect(row).toHaveLength(n);
    // The 7 × 7 finder patterns start with a full dark row at three corners.
    for (const [r, c] of [
      [0, 0],
      [0, n - 7],
      [n - 7, 0],
    ] as const) {
      expect(matrix[r]?.slice(c, c + 7).every(Boolean)).toBe(true);
    }
  });
});

describe("qrPath", () => {
  it("draws one unit square per dark module", () => {
    expect(
      qrPath([
        [true, false],
        [false, true],
      ]),
    ).toBe("M0 0h1v1h-1zM1 1h1v1h-1z");
  });
});
