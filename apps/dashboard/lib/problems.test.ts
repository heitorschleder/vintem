import { describe, expect, it } from "vitest";
import { problemMessage } from "./problems";
import { ApiError } from "./payments-client";

describe("problemMessage", () => {
  it.each([
    ["insufficient-balance", "Your balance does not cover this refund. Wait for new payments to settle, then try again."],
    ["last-api-key", "This is your only active key. Create another key before revoking it."],
    ["endpoint-limit", "You already have 5 webhook endpoints. Delete one to add another."],
    [
      "ledger-unavailable",
      "The ledger is unavailable. The operation is recorded and finishes on its own when the ledger is back. To check, submit this same form again without reloading the page.",
    ],
    [
      "unavailable",
      "The payments service cannot be reached. Check that it is running, then submit this same form again without reloading the page, so nothing is applied twice.",
    ],
  ])("explains %s", (type, message) => {
    expect(problemMessage(new ApiError(422, type, "detail from the API"))).toBe(message);
  });

  it("shows the API's own detail for validation errors", () => {
    expect(problemMessage(new ApiError(422, "validation", "url must be an absolute http or https URL"))).toBe(
      "url must be an absolute http or https URL",
    );
  });

  it("falls back to the status code", () => {
    expect(problemMessage(new ApiError(500, "unknown", ""))).toBe("The payments service returned an error (status 500).");
  });
});
