"use server";

import { formatMinor, parseAmount } from "@heitorschleder/trama";
import { revalidatePath } from "next/cache";
import { done, failed, formText, fromError, type ActionResult } from "@/lib/action-result";
import { api } from "@/lib/api";
import { expiresAtFor } from "@/lib/links";
import type { PaymentLink } from "@/lib/types";

export async function createLink(_previous: ActionResult, form: FormData): Promise<ActionResult> {
  const amount = parseAmount(formText(form, "amount"));
  if (!amount.ok) return failed(amount.error);
  if (amount.minor <= 0) return failed("Enter an amount greater than zero.");
  const description = formText(form, "description");
  if (!description) return failed("Enter what the buyer is paying for.");
  const expiresAt = expiresAtFor(formText(form, "expiry"), new Date());
  if (expiresAt === undefined) return failed("This form is out of date. Reload the page and try again.");
  try {
    const link = await api<PaymentLink>("/payment-links", {
      method: "POST",
      body: { amountMinor: amount.minor, currency: "BRL", description, ...(expiresAt ? { expiresAt } : {}) },
    });
    revalidatePath("/payment-links");
    return done(
      `Link created for ${link.description} (${formatMinor(link.amountMinor, link.currency)}). Copy it from the list below.`,
    );
  } catch (error) {
    return fromError(error);
  }
}
