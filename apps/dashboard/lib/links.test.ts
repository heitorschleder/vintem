import { describe, expect, it } from "vitest";
import { EXPIRY_PRESETS, expiresAtFor, linkState, linkStatus } from "./links";

const NOW = new Date("2026-12-08T12:00:00Z");

describe("expiresAtFor", () => {
  it("adds the preset's duration to now", () => {
    expect(expiresAtFor("1h", NOW)).toBe("2026-12-08T13:00:00.000Z");
    expect(expiresAtFor("24h", NOW)).toBe("2026-12-09T12:00:00.000Z");
    expect(expiresAtFor("7d", NOW)).toBe("2026-12-15T12:00:00.000Z");
    expect(expiresAtFor("30d", NOW)).toBe("2027-01-07T12:00:00.000Z");
  });

  it("never expires when the preset says so", () => {
    expect(expiresAtFor("none", NOW)).toBeNull();
  });

  it("an unknown preset is undefined", () => {
    expect(expiresAtFor("90d", NOW)).toBeUndefined();
  });

  it("offers every preset it knows", () => {
    for (const preset of EXPIRY_PRESETS) expect(expiresAtFor(preset.value, NOW)).not.toBeUndefined();
  });
});

describe("linkStatus", () => {
  it("labels each status", () => {
    expect(linkStatus("OPEN")).toMatchObject({ label: "Open", tone: "info" });
    expect(linkStatus("PAID")).toMatchObject({ label: "Paid", tone: "success" });
    expect(linkStatus("EXPIRED")).toMatchObject({ label: "Expired", tone: "neutral" });
  });
});

describe("linkState", () => {
  it("an open link whose payment is being posted is processing, not payable", () => {
    expect(linkState({ status: "OPEN", processing: true })).toBe("processing");
    expect(linkState({ status: "OPEN", processing: false })).toBe("payable");
    expect(linkState({ status: "PAID", processing: false })).toBe("paid");
    expect(linkState({ status: "EXPIRED", processing: false })).toBe("expired");
  });
});
