import { describe, expect, it } from "vitest";
import { canChange } from "./roles";
import type { MerchantView } from "./types";

const base: MerchantView = { id: "m", name: "M", ledgerAccountId: "l", createdAt: "", apiKeyId: null, user: null, sampleData: null };

describe("canChange", () => {
  it("is true for owners only", () => {
    expect(canChange({ ...base, user: { id: "u", name: "A", email: "a@x", role: "OWNER" } })).toBe(true);
    expect(canChange({ ...base, user: { id: "u", name: "A", email: "a@x", role: "VIEWER" } })).toBe(false);
    expect(canChange(base)).toBe(false);
  });
});
