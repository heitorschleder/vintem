import { expect, test, type APIRequestContext } from "@playwright/test";
import { randomUUID } from "node:crypto";
import { createMerchant, freshApprovedCard, payments, signIn } from "./sandbox";

const WALLET_URL = process.env.WALLET_URL ?? "http://localhost:8413";
// Ana Lima (sample), the wallet holder the compose stack seeds (README "Sandbox data").
const ANA = { document: "52998224725", password: "vintem-sandbox" };

interface Link {
  id: string;
  url: string;
}

/** Pays a Pix copy-and-paste code from Ana's Vintém wallet, as the wallet app does (E1). */
async function payFromWallet(request: APIRequestContext, copyPaste: string) {
  const session = await request.post(`${WALLET_URL}/sessions`, { data: ANA });
  expect(session.ok(), `wallet sign-in → ${session.status()}`).toBeTruthy();
  const token = (await session.json()).token as string;
  const paid = await request.post(`${WALLET_URL}/pix/charge-payments`, {
    headers: { Authorization: `Bearer ${token}`, "Idempotency-Key": randomUUID() },
    data: { copyPaste },
  });
  expect(paid.ok(), `wallet pays → ${paid.status()}`).toBeTruthy();
  expect((await paid.json()).status).toBe("COMPLETED");
}

test("an owner creates a link and a buyer pays it from the wallet", async ({ page, browser, request }) => {
  const key = await createMerchant(request, "E2E Empório");
  await signIn(page, key);
  await page.getByRole("navigation", { name: "Main" }).getByRole("link", { name: "Payment links" }).click();
  await expect(page.getByRole("heading", { level: 1 })).toHaveText("Payment links");
  await expect(page.getByText("No payment links yet")).toBeVisible();

  await page.getByLabel("What the buyer pays for").fill("Cesta e2e");
  await page.getByLabel("Amount (R$)").fill("12,34");
  await page.getByLabel("Expires").selectOption("24h");
  await page.getByRole("button", { name: "Create link" }).click();
  await expect(page.getByText("Link created for Cesta e2e (R$ 12,34).")).toBeVisible();
  const row = page.getByRole("row").filter({ hasText: "Cesta e2e" });
  await expect(row).toContainText("R$ 12,34");
  await expect(row).toContainText("Open");

  const links = await payments<{ data: Link[] }>(request, key, "GET", "/payment-links");
  const url = links.data[0]!.url;

  // The buyer has no dashboard session.
  const buyer = await (await browser.newContext()).newPage();
  await buyer.goto(new URL(url).pathname);
  await expect(buyer.getByText("Payment to E2E Empório")).toBeVisible();
  await expect(buyer.getByRole("heading", { level: 1 })).toHaveText("Cesta e2e");
  await buyer.getByRole("button", { name: "Show Pix code" }).click();
  await expect(buyer.getByRole("img", { name: /Pix QR code for R\$ 12,34/ })).toBeVisible();
  const copyPaste = await buyer.getByLabel("Pix copy and paste").inputValue();
  expect(copyPaste).toMatch(/^000201/);

  await payFromWallet(request, copyPaste);

  // The page polls; no reload.
  await expect(buyer.getByText(/^Paid on /)).toBeVisible({ timeout: 15_000 });
  await expect(buyer.getByRole("button", { name: "Show Pix code" })).toHaveCount(0);

  await page.reload();
  await expect(row).toContainText("Paid");
  await row.getByRole("link", { name: "View payment" }).click();
  await expect(page.getByRole("heading", { level: 1 })).toHaveText("Cesta e2e");
});

test("a buyer pays by card after a declined card", async ({ browser, request }) => {
  const key = await createMerchant(request, "E2E Papelaria");
  const link = await payments<Link>(request, key, "POST", "/payment-links", {
    amountMinor: 2500,
    currency: "BRL",
    description: "Caderno e2e",
  });
  const buyer = await (await browser.newContext()).newPage();
  await buyer.goto(new URL(link.url).pathname);

  const fill = async (number: string) => {
    await buyer.getByLabel("Card number").fill(number);
    await buyer.getByLabel("Expiry (MM/YY)").fill("12/35");
    await buyer.getByLabel("Security code").fill("123");
    await buyer.getByLabel("Name on the card").fill("Ana Lima");
    await buyer.getByRole("button", { name: "Pay R$ 25,00" }).click();
  };
  await fill("4000000000000051");
  await expect(buyer.getByText("The card was declined: insufficient funds.")).toBeVisible();

  await fill(freshApprovedCard());
  await expect(buyer.getByText(/^Paid on /)).toBeVisible();
  const paid = await payments<{ status: string; paymentId: string }>(request, key, "GET", `/payment-links/${link.id}`);
  expect(paid.status).toBe("PAID");
  const payment = await payments<{ status: string }>(request, key, "GET", `/payments/${paid.paymentId}`);
  expect(payment.status).toBe("CAPTURED");
});

test("an unknown link is not found", async ({ page }) => {
  await page.goto(`/pay/${randomUUID()}`);
  await expect(page.getByRole("heading", { name: "Payment link not found" })).toBeVisible();
});
