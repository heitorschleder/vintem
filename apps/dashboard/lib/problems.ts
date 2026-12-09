import type { ApiError } from "./payments-client";

/** What a merchant reads for each payments problem the dashboard can trigger. */
const MESSAGES: Record<string, string> = {
  "insufficient-balance": "Your balance does not cover this refund. Wait for new payments to settle, then try again.",
  "amount-exceeds-available": "That is more than this payment has left to capture or refund.",
  "invalid-state": "This payment's status changed. Reload the page to see what you can do now.",
  "payment-not-found": "This payment does not exist or belongs to another merchant.",
  forbidden: "Your role can see this account but not change it. Ask an owner.",
  "invite-not-found": "This invite no longer exists. It may have been accepted, revoked or expired.",
  "member-not-found": "This person is no longer on the team.",
  "last-owner": "An account needs at least one owner. Invite another owner before removing this one.",
  "email-taken": "This e-mail address already has a Vintém dashboard user.",
  "last-api-key": "This is your only active key. Create another key before revoking it.",
  "api-key-not-found": "This key no longer exists.",
  "endpoint-limit": "You already have 5 webhook endpoints. Delete one to add another.",
  "endpoint-not-found": "This webhook endpoint was already deleted.",
  "delivery-not-found": "This delivery does not exist.",
  "payment-link-not-found": "This payment link does not exist.",
  "payment-link-paid": "This payment link is already paid.",
  "payment-link-expired": "This payment link has expired.",
  "payment-link-payment-in-progress": "A payment of this link is being processed. Wait a few seconds and reload.",
  "idempotency-in-progress": "The same request is still being processed. Wait a moment and reload.",
  "idempotency-conflict": "This form was already used for a different request. Reload the page and try again.",
  // The operation is recorded as PENDING and the payments service finishes it (ADR 0004). Resending
  // the same form reuses its idempotency key; reloading makes a new key and could apply it twice.
  "ledger-unavailable":
    "The ledger is unavailable. The operation is recorded and finishes on its own when the ledger is back. To check, submit this same form again without reloading the page.",
  unavailable:
    "The payments service cannot be reached. Check that it is running, then submit this same form again without reloading the page, so nothing is applied twice.",
};

/** Sign-in and invite answers: a wrong password, a locked address, or anything {@link problemMessage} knows. */
export function signInError(error: ApiError): string {
  if (error.type === "invalid-credentials") return "E-mail address or password is wrong.";
  if (error.type === "too-many-attempts") {
    const minutes = Math.max(1, Math.ceil((error.retryAfterSeconds ?? 900) / 60));
    return `Too many failed sign-ins. Try again in ${minutes} minute${minutes === 1 ? "" : "s"}.`;
  }
  return problemMessage(error);
}

export function problemMessage(error: ApiError): string {
  if (error.type === "validation" && error.detail) return error.detail;
  return MESSAGES[error.type] ?? `The payments service returned an error (status ${error.status}).`;
}
