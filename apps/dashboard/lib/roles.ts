import type { MerchantView, Role } from "./types";

export const ROLE_LABELS: Record<Role, string> = { OWNER: "Owner", VIEWER: "Viewer" };

/** Only owners change things; the payments API answers 403 to a viewer anyway (ADR 0021). */
export function canChange(merchant: MerchantView): boolean {
  return merchant.user?.role === "OWNER";
}
