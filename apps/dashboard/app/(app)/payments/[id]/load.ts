import { notFound } from "next/navigation";
import { api } from "@/lib/api";
import { isUuid } from "@/lib/ids";
import { ApiError } from "@/lib/payments-client";
import type { Payment } from "@/lib/types";


/** The payment, or the not-found page when the id is malformed or belongs to another merchant. */
export async function loadPayment(id: string): Promise<Payment> {
  if (!isUuid(id)) notFound();
  try {
    return await api<Payment>(`/payments/${id}`);
  } catch (error) {
    if (error instanceof ApiError && error.status === 404) notFound();
    throw error;
  }
}
