import { describe, expect, it } from "vitest";
import { formatDateTime } from "./dates";

describe("formatDateTime", () => {
  it("formats in the São Paulo time zone by default", () => {
    expect(formatDateTime("2026-11-29T17:05:00Z")).toBe("29 Nov 2026, 14:05");
  });

  it("uses a 24-hour clock", () => {
    expect(formatDateTime("2026-11-30T01:30:00Z")).toBe("29 Nov 2026, 22:30");
  });
});

describe("formatDateTime with seconds", () => {
  it("adds seconds for attempt logs", () => {
    expect(formatDateTime("2026-11-29T17:05:09Z", { seconds: true })).toBe("29 Nov 2026, 14:05:09");
  });
});
