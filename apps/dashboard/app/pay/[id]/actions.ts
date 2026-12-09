"use server";

import { revalidatePath } from "next/cache";
import { done, failed, formText, IDLE, type ActionResult } from "@/lib/action-result";
import { isUuid } from "@/lib/ids";
import { ApiError, paymentsFetch } from "@/lib/payments-client";
import { problemMessage } from "@/lib/problems";
import type { LinkCardResult } from "@/lib/types";

const STALE = "This page is out of date. Reload it and try again.";

/** Why a sandbox card was declined, in the buyer's words. */
const DECLINES: Record<string, string> = {
  insufficient_funds: "insufficient funds",
  do_not_honor: "the card issuer did not approve it",
  expired_card: "the card has expired",
  risk_declined: "it was blocked by fraud checks",
};

/** The link changed under the buyer (paid or expired): re-render the page, which says so. */
function changedMeanwhile(error: unknown): boolean {
  return (
    error instanceof ApiError &&
    ["payment-link-paid", "payment-link-expired", "payment-link-payment-in-progress"].includes(error.type)
  );
}

function refused(error: unknown): ActionResult {
  if (error instanceof ApiError) return failed(problemMessage(error));
  throw error;
}

export async function showPix(_previous: ActionResult, form: FormData): Promise<ActionResult> {
  const id = formText(form, "linkId");
  if (!isUuid(id)) return failed(STALE);
  try {
    await paymentsFetch(null, `/public/payment-links/${id}/pix`, { method: "POST" });
  } catch (error) {
    if (!changedMeanwhile(error)) return refused(error);
  }
  revalidatePath(`/pay/${id}`);
  return IDLE;
}

function expiry(value: string): { month: number; year: number } | null {
  const match = /^(\d{1,2})\s*\/\s*(\d{2}|\d{4})$/.exec(value);
  if (!match) return null;
  const month = Number(match[1]);
  const year = match[2]!.length === 2 ? 2000 + Number(match[2]) : Number(match[2]);
  return month >= 1 && month <= 12 ? { month, year } : null;
}

export async function payByCard(_previous: ActionResult, form: FormData): Promise<ActionResult> {
  const id = formText(form, "linkId");
  const key = formText(form, "idempotencyKey");
  if (!isUuid(id) || !key) return failed(STALE);
  const number = formText(form, "number").replace(/[\s-]/g, "");
  if (!/^\d{12,19}$/.test(number)) return failed("Enter the card number.");
  const expires = expiry(formText(form, "expiry"));
  if (!expires) return failed("Enter the expiry as MM/YY, as printed on the card.");
  const cvc = formText(form, "cvc");
  if (!/^\d{3,4}$/.test(cvc)) return failed("Enter the 3 or 4 digit security code.");
  const holderName = formText(form, "holderName");
  if (!holderName) return failed("Enter the name on the card.");

  let result: LinkCardResult;
  try {
    result = await paymentsFetch<LinkCardResult>(null, `/public/payment-links/${id}/card`, {
      method: "POST",
      idempotencyKey: key,
      body: { card: { number, expMonth: expires.month, expYear: expires.year, cvc, holderName } },
    });
  } catch (error) {
    if (!changedMeanwhile(error)) return refused(error);
    revalidatePath(`/pay/${id}`);
    return IDLE;
  }
  revalidatePath(`/pay/${id}`);
  switch (result.payment.status) {
    case "DECLINED": {
      const why = DECLINES[result.payment.declineReason ?? ""] ?? "the card issuer did not approve it";
      return failed(`The card was declined: ${why}. Try another card or pay with Pix.`);
    }
    case "AUTHORIZED":
      return done("Card approved. The payment is being confirmed; this page updates when it is.");
    default:
      return IDLE;
  }
}
