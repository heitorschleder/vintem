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

export type Role = "OWNER" | "VIEWER";

export interface DashboardUser {
  id: string;
  name: string;
  email: string;
  role: Role;
}

/** The dashboard always calls with a user session, so {@code user} is set and {@code apiKeyId} is null. */
export interface MerchantView {
  id: string;
  name: string;
  ledgerAccountId: string;
  createdAt: string;
  apiKeyId: string | null;
  user: DashboardUser | null;
  /** Set when the payments service generated a sample history for this merchant (sandbox demo). */
  sampleData: SampleData | null;
}

/** The local days the sample history covers, and the seed that reproduces it. */
export interface SampleData {
  firstDay: string;
  lastDay: string;
  seed: number;
}

export interface SessionCreated {
  token: string;
  expiresAt: string;
  user: DashboardUser;
  merchant: { id: string; name: string };
}

export interface TeamMember {
  id: string;
  name: string;
  email: string;
  role: Role;
  createdAt: string;
  you: boolean;
}

export interface PendingInvite {
  id: string;
  email: string;
  role: Role;
  createdAt: string;
  expiresAt: string;
}

export interface Team {
  members: TeamMember[];
  invites: PendingInvite[];
}

export interface IssuedInvite {
  id: string;
  email: string;
  role: Role;
  expiresAt: string;
  token: string;
}

export interface InvitePreview {
  merchantName: string;
  email: string;
  role: Role;
  expiresAt: string;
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

export type PaymentLinkStatus = "OPEN" | "PAID" | "EXPIRED";

export interface PaymentLink {
  id: string;
  /** The public pay page buyers open. */
  url: string;
  status: PaymentLinkStatus;
  amountMinor: number;
  currency: string;
  description: string;
  expiresAt: string | null;
  /** The payment that paid the link. */
  paymentId: string | null;
  paidAt: string | null;
  createdAt: string;
}

export interface PaymentLinkPage {
  data: PaymentLink[];
  hasMore: boolean;
}

/** A payment link as its buyer sees it (no credential needed). */
export interface PublicPaymentLink {
  id: string;
  merchantName: string;
  amountMinor: number;
  currency: string;
  description: string;
  status: PaymentLinkStatus;
  expiresAt: string | null;
  paidAt: string | null;
  /** A payment of the open link is being posted; it turns PAID when that finishes. */
  processing: boolean;
  /** The open Pix charge, once a buyer asked for it. */
  pix: { copyPaste: string; expiresAt: string } | null;
}

export interface LinkCardResult {
  link: PublicPaymentLink;
  payment: { status: "CAPTURED" | "DECLINED" | "AUTHORIZED"; declineReason: string | null; last4: string | null };
}

/** GET /payments/report: days are local dates in `timeZone`, every one listed. */
export interface PaymentReport {
  from: string;
  to: string;
  timeZone: string;
  currency: string;
  days: { date: string; paymentCount: number; volumeMinor: number; refundedMinor: number }[];
  methods: { method: PaymentMethod; paymentCount: number; volumeMinor: number }[];
  cards: { approved: number; declined: number; declineReasons: { reason: string; count: number }[] };
  refunds: { count: number; amountMinor: number };
}
