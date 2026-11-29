"use server";

import { revalidatePath } from "next/cache";
import { done, failed, formText, fromError, type ActionResult } from "@/lib/action-result";
import { api } from "@/lib/api";
import { formatMinor, parseAmount } from "@/lib/money";
import type { Payment } from "@/lib/types";

const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

/**
 * Each payment form carries an idempotency key minted when the page was rendered. A double click
 * or a resubmitted form sends the same key, so the payments API applies the operation once.
 */
function operation(form: FormData): { id: string; key: string } | null {
  const id = formText(form, "paymentId");
  const key = formText(form, "idempotencyKey");
  return UUID.test(id) && key.length > 0 && key.length <= 255 ? { id, key } : null;
}

const STALE_FORM = "This form is out of date. Reload the page and try again.";

function refresh(id: string) {
  revalidatePath(`/payments/${id}`);
  revalidatePath("/payments");
}

export async function capturePayment(_previous: ActionResult, form: FormData): Promise<ActionResult> {
  const op = operation(form);
  if (!op) return failed(STALE_FORM);
  try {
    const payment = await api<Payment>(`/payments/${op.id}/capture`, { method: "POST", idempotencyKey: op.key });
    refresh(op.id);
    return done(`Captured ${formatMinor(payment.capturedMinor, payment.currency)}.`);
  } catch (error) {
    return fromError(error);
  }
}

export async function voidPayment(_previous: ActionResult, form: FormData): Promise<ActionResult> {
  const op = operation(form);
  if (!op) return failed(STALE_FORM);
  try {
    await api<Payment>(`/payments/${op.id}/void`, { method: "POST", idempotencyKey: op.key });
    refresh(op.id);
    return done("Authorization voided. No money moved.");
  } catch (error) {
    return fromError(error);
  }
}

export async function refundPayment(_previous: ActionResult, form: FormData): Promise<ActionResult> {
  const op = operation(form);
  if (!op) return failed(STALE_FORM);
  const amount = parseAmount(formText(form, "amount"));
  if (!amount.ok) return failed(amount.error);
  try {
    // The API checks the amount against what is left to refund. Checking here first would turn a
    // replayed request (same key, already applied) into an error although the refund went through.
    const payment = await api<Payment>(`/payments/${op.id}/refunds`, {
      method: "POST",
      body: { amountMinor: amount.minor },
      idempotencyKey: op.key,
    });
    refresh(op.id);
    return done(`Refunded ${formatMinor(amount.minor, payment.currency)}.`);
  } catch (error) {
    return fromError(error);
  }
}
