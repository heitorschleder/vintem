import { expect, type APIRequestContext, type Page } from "@playwright/test";
import { randomUUID } from "node:crypto";

export const PAYMENTS_URL = process.env.PAYMENTS_URL ?? "http://localhost:8411";
const LEDGER_URL = process.env.LEDGER_URL ?? "http://localhost:8410";
const ADMIN_TOKEN = process.env.PAYMENTS_ADMIN_TOKEN ?? "sandbox-admin-token";

export const PASSWORD = "e2e password 123";

/** Owner credentials of each merchant this run created, by the merchant's API key. */
const owners = new Map<string, { email: string; password: string }>();

/**
 * A fresh merchant on its own ledger wallet, so tests never share data. Returns its API key; its first
 * owner is created through the operator's invite and is who {@link signIn} signs in as.
 */
export async function createMerchant(
  request: APIRequestContext,
  name = "E2E merchant",
  ownerEmail = `owner-${randomUUID()}@example.com`,
): Promise<string> {
  const account = await request.post(`${LEDGER_URL}/accounts`, {
    data: { code: `e2e:${randomUUID()}`, name: `${name} wallet`, type: "LIABILITY", currency: "BRL" },
  });
  expect(account.ok()).toBeTruthy();
  const email = ownerEmail;
  const merchant = await request.post(`${PAYMENTS_URL}/admin/merchants`, {
    headers: { "X-Admin-Token": ADMIN_TOKEN },
    data: { name, ledgerAccountId: (await account.json()).id, ownerEmail: email },
  });
  expect(merchant.ok()).toBeTruthy();
  const created = await merchant.json();
  await acceptInvite(request, created.ownerInvite.token, "Marta Souza");
  owners.set(created.apiKey.key, { email, password: PASSWORD });
  return created.apiKey.key;
}

/** Accepts an invite through the API; returns the new user's session token. */
export async function acceptInvite(request: APIRequestContext, token: string, name: string): Promise<string> {
  const accepted = await request.post(`${PAYMENTS_URL}/invites/${token}/accept`, { data: { name, password: PASSWORD } });
  expect(accepted.ok(), `accept invite → ${accepted.status()}`).toBeTruthy();
  return (await accepted.json()).token;
}

/** A session token of the merchant's owner, for API calls only a dashboard user may make (the team). */
export async function ownerSession(request: APIRequestContext, key: string): Promise<string> {
  const owner = owners.get(key);
  if (!owner) throw new Error("not a merchant created by createMerchant in this run");
  const session = await request.post(`${PAYMENTS_URL}/sessions`, { data: owner });
  expect(session.ok()).toBeTruthy();
  return (await session.json()).token;
}

/** Invites {@code email} as {@code role} and accepts it; returns the new member's id and credentials. */
export async function addMember(
  request: APIRequestContext,
  key: string,
  role: "OWNER" | "VIEWER",
  name: string,
  email = `${role.toLowerCase()}-${randomUUID()}@example.com`,
) {
  const invite = await payments<{ token: string }>(request, await ownerSession(request, key), "POST", "/team/invites", {
    email,
    role,
  });
  const token = await acceptInvite(request, invite.token, name);
  const me = await payments<{ user: { id: string } }>(request, token, "GET", "/merchant");
  return { id: me.user.id, email, password: PASSWORD };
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

/** Signs in as the owner of the merchant whose API key is {@code key}. */
export async function signIn(page: Page, key: string) {
  const owner = owners.get(key);
  if (!owner) throw new Error("not a merchant created by createMerchant in this run");
  await signInAs(page, owner.email, owner.password);
}

export async function signInAs(page: Page, email: string, password: string) {
  await page.goto("/login");
  await page.getByLabel("E-mail address").fill(email);
  await page.getByLabel("Password").fill(password);
  await page.getByRole("button", { name: "Sign in" }).click();
  await expect(page).toHaveURL(/\/payments$/);
}

/**
 * A Luhn-valid card number the sandbox approves, new on every run. Antifraud counts a card's uses
 * across merchants (card_velocity, ADR 0008), so a shared test card would show a risk score that
 * depends on what ran before the recording.
 */
export function freshApprovedCard(): string {
  const digits = [4, 2, ...Array.from({ length: 13 }, () => Math.floor(Math.random() * 10))];
  digits[14] = 1; // never ends in 0005 or 0051, the sandbox's decline numbers
  let sum = 0;
  for (let i = 0; i < 15; i++) {
    const fromRight = 15 - i; // position counted from the check digit, which is position 0
    const d = digits[i]!;
    sum += fromRight % 2 === 1 ? (d * 2 > 9 ? d * 2 - 9 : d * 2) : d;
  }
  return [...digits, (10 - (sum % 10)) % 10].join("");
}
