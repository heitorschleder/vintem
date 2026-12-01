/** Shapes of the payments API responses (see services/payments). Instants are ISO-8601 strings. */

export type PaymentMethod = "CARD" | "PIX";

export type PaymentStatus =
  | "PENDING"
  | "AUTHORIZED"
  | "CAPTURED"
  | "PARTIALLY_REFUNDED"
  | "REFUNDED"
  | "VOIDED"
  | "DECLINED"
  | "PAID"
  | "EXPIRED";

export interface RiskSignal {
  rule: string;
  score: number;
  reason: string;
}

export interface Payment {
  id: string;
  method: PaymentMethod;
  status: PaymentStatus;
  merchantId: string;
  amountMinor: number;
  currency: string;
  capturedMinor: number;
  refundedMinor: number;
  description: string | null;
  declineReason: string | null;
  risk: { score: number; signals: RiskSignal[] } | null;
  card: { last4: string } | null;
  pix: { txid: string; copyPaste: string; expiresAt: string } | null;
  createdAt: string;
  updatedAt: string;
}

export interface PaymentPage {
  data: Payment[];
  hasMore: boolean;
}

export interface MerchantView {
  id: string;
  name: string;
  ledgerAccountId: string;
  createdAt: string;
  apiKeyId: string;
}

export interface ApiKey {
  id: string;
  label: string;
  hint: string;
  createdAt: string;
  lastUsedAt: string | null;
  revokedAt: string | null;
}

export interface IssuedKey {
  id: string;
  label: string;
  hint: string;
  createdAt: string;
  key: string;
}

export interface WebhookEndpoint {
  id: string;
  url: string;
  createdAt: string;
}

export interface CreatedEndpoint extends WebhookEndpoint {
  secret: string;
}

export type DeliveryStatus = "PENDING" | "SUCCEEDED" | "FAILED";

export interface DeliveryAttempt {
  attemptedAt: string;
  responseStatus: number | null;
  error: string | null;
  durationMs: number;
}

export interface Delivery {
  id: string;
  endpointId: string;
  eventId: string;
  eventType: string;
  payload: unknown;
  status: DeliveryStatus;
  attemptCount: number;
  nextAttemptAt: string | null;
  lastResponseStatus: number | null;
  lastError: string | null;
  createdAt: string;
  completedAt: string | null;
  attempts?: DeliveryAttempt[];
}

export interface DataList<T> {
  data: T[];
}

/** GET /payments/summary: counts by creation time, money by when it moved, in [from, to). */
export interface PaymentSummary {
  from: string;
  to: string;
  currency: string;
  paymentCount: number;
  cardApproved: number;
  cardDeclined: number;
  volumeMinor: number;
  refundedMinor: number;
  refundCount: number;
}

export type OperationType = "CAPTURE" | "PIX_SETTLEMENT" | "REFUND";
export type OperationStatus = "PENDING" | "SUCCEEDED" | "FAILED";

/** GET /payments/{id}/operations: one money-moving step of a payment. */
export interface PaymentOperation {
  id: string;
  type: OperationType;
  amountMinor: number;
  status: OperationStatus;
  failureReason: string | null;
  createdAt: string;
  completedAt: string | null;
}
