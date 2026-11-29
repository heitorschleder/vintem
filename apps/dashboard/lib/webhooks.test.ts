import { describe, expect, it } from "vitest";
import { deliveryStatus, lastResponse } from "./webhooks";

describe("deliveryStatus", () => {
  it("reads a pending delivery with failed attempts as retrying", () => {
    expect(deliveryStatus({ status: "PENDING", attemptCount: 2 })).toEqual({ label: "Retrying", tone: "warning" });
  });

  it.each([
    ["PENDING", 0, "Pending", "info"],
    ["SUCCEEDED", 1, "Succeeded", "success"],
    ["FAILED", 8, "Failed", "danger"],
  ] as const)("%s after %i attempts reads %s", (status, attemptCount, label, tone) => {
    expect(deliveryStatus({ status, attemptCount })).toEqual({ label, tone });
  });
});

describe("lastResponse", () => {
  it("shows the HTTP status", () => {
    expect(lastResponse({ responseStatus: 503, error: null })).toBe("HTTP 503");
  });

  it("shows the error when the endpoint did not answer", () => {
    expect(lastResponse({ responseStatus: null, error: "connection failed: ConnectException" })).toBe(
      "connection failed: ConnectException",
    );
  });

  it("shows a dash before the first attempt", () => {
    expect(lastResponse({ responseStatus: null, error: null })).toBe("—");
  });
});
