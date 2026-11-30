import { expect, type APIRequestContext, type Page } from "@playwright/test";
import { randomUUID } from "node:crypto";

export const PAYMENTS_URL = process.env.PAYMENTS_URL ?? "http://localhost:8411";
const LEDGER_URL = process.env.LEDGER_URL ?? "http://localhost:8410";
const ADMIN_TOKEN = process.env.PAYMENTS_ADMIN_TOKEN ?? "sandbox-admin-token";

/** A fresh merchant on its own ledger wallet, so tests never share data. Returns its API key. */
export async function createMerchant(request: APIRequestContext, name = "E2E merchant"): Promise<string> {
  const account = await request.post(`${LEDGER_URL}/accounts`, {
    data: { code: `e2e:${randomUUID()}`, name: `${name} wallet`, type: "LIABILITY", currency: "BRL" },
  });
  expect(account.ok()).toBeTruthy();
  const merchant = await request.post(`${PAYMENTS_URL}/admin/merchants`, {
    headers: { "X-Admin-Token": ADMIN_TOKEN },
    data: { name, ledgerAccountId: (await account.json()).id },
  });
  expect(merchant.ok()).toBeTruthy();
  return (await merchant.json()).apiKey.key;
}

export async function payments<T>(
  request: APIRequestContext,
  key: string,
  method: "GET" | "POST" | "DELETE",
  path: string,
  data?: unknown,
): Promise<T> {
  const response = await request.fetch(`${PAYMENTS_URL}${path}`, {
    method,
    headers: { Authorization: `Bearer ${key}`, ...(method === "POST" ? { "Idempotency-Key": randomUUID() } : {}) },
    data,
  });
  expect(response.ok(), `${method} ${path} → ${response.status()}`).toBeTruthy();
  return (response.status() === 204 ? undefined : await response.json()) as T;
}

interface Payment {
  id: string;
  refundedMinor: number;
}

export async function capturedCardPayment(
  request: APIRequestContext,
  key: string,
  amountMinor: number,
  description: string,
  cardNumber = "4111111111111111",
) {
  const payment = await payments<Payment>(request, key, "POST", "/payments/card", {
    amountMinor,
    currency: "BRL",
    description,
    card: { number: cardNumber, expMonth: 12, expYear: 2035, cvc: "123", holderName: "Ana Lima" },
  });
  await payments(request, key, "POST", `/payments/${payment.id}/capture`);
  return payment.id;
}

export async function signIn(page: Page, key: string) {
  await page.goto("/login");
  await page.getByLabel("API key").fill(key);
  await page.getByRole("button", { name: "Sign in" }).click();
  await expect(page).toHaveURL(/\/payments$/);
}
