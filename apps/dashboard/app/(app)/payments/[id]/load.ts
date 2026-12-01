import { notFound } from "next/navigation";
import { api } from "@/lib/api";
import { isUuid } from "@/lib/ids";
import { ApiError } from "@/lib/payments-client";
import { orNull } from "@/lib/summary";
import type { DataList, Payment, PaymentOperation } from "@/lib/types";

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

/** The payment's operations for its timeline, or null when they could not be loaded. */
export async function loadOperations(id: string): Promise<PaymentOperation[] | null> {
  const result = await orNull(() => api<DataList<PaymentOperation>>(`/payments/${id}/operations`));
  return result?.data ?? null;
}
