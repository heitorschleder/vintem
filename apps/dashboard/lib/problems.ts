import type { ApiError } from "./payments-client";

/** What a merchant reads for each payments problem the dashboard can trigger. */
const MESSAGES: Record<string, string> = {
  "insufficient-balance": "Your balance does not cover this refund. Wait for new payments to settle, then try again.",
  "amount-exceeds-available": "That is more than this payment has left to capture or refund.",
  "invalid-state": "This payment's status changed. Reload the page to see what you can do now.",
  "payment-not-found": "This payment does not exist or belongs to another merchant.",
  "last-api-key": "This is your only active key. Create another key before revoking it.",
  "api-key-not-found": "This key no longer exists.",
  "endpoint-limit": "You already have 5 webhook endpoints. Delete one to add another.",
  "endpoint-not-found": "This webhook endpoint was already deleted.",
  "delivery-not-found": "This delivery does not exist.",
  "idempotency-in-progress": "The same request is still being processed. Wait a moment and reload.",
  "idempotency-conflict": "This form was already used for a different request. Reload the page and try again.",
  "ledger-unavailable": "The ledger is unavailable, so no money moved. Try again in a few seconds.",
  unavailable: "The payments service cannot be reached. Check that it is running and try again.",
};

export function problemMessage(error: ApiError): string {
  if (error.type === "validation" && error.detail) return error.detail;
  return MESSAGES[error.type] ?? `The payments service returned an error (status ${error.status}).`;
}
