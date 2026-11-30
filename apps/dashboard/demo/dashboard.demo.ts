import { expect, test } from "@playwright/test";
import { statSync } from "node:fs";
import { capturedCardPayment, createMerchant, payments, PAYMENTS_URL, signIn } from "../e2e/sandbox";
import { hold, saveGif } from "./record";

interface Payment {
  id: string;
  pix?: { txid: string };
}

const card = (number: string) => ({ number, expMonth: 12, expYear: 2035, cvc: "123", holderName: "Ana Lima" });

test("records the merchant dashboard", async ({ page, request }) => {
  // A fresh sample merchant per run, so the list shows exactly these payments.
  const key = await createMerchant(request, "Livraria Aurora (sample)");
  await payments(request, key, "POST", "/payments/pix", { amountMinor: 4590, currency: "BRL", description: "Order 2041" });
  const paid = await payments<Payment>(request, key, "POST", "/payments/pix", { amountMinor: 8900, currency: "BRL", description: "Order 2042" });
  expect((await request.post(`${PAYMENTS_URL}/sandbox/pix/${paid.pix!.txid}/pay`)).ok()).toBeTruthy();
  await capturedCardPayment(request, key, 12000, "Order 2043");
  await payments(request, key, "POST", "/payments/card", { amountMinor: 6450, currency: "BRL", description: "Order 2044", card: card("4111111111111111") });
  await payments(request, key, "POST", "/payments/card", { amountMinor: 21000, currency: "BRL", description: "Order 2045", card: card("4000000000070005") });

  await signIn(page, key);
  await expect(page.getByRole("row").filter({ hasText: "Order 2043" })).toContainText("Captured");
  await hold(page, 2500);

  await page.getByRole("link", { name: "Order 2043" }).click();
  await expect(page.getByRole("heading", { level: 1 })).toHaveText("Order 2043");
  await hold(page);
  await page.getByLabel("Amount (R$)").pressSequentially("20,00", { delay: 80 });
  await page.getByRole("button", { name: "Refund" }).click();
  await expect(page.getByText("Refunded R$ 20,00.")).toBeVisible();
  await hold(page, 2500);

  await page.getByRole("link", { name: "API keys" }).click();
  await page.getByLabel("Label").pressSequentially("Checkout server", { delay: 60 });
  await page.getByRole("button", { name: "Create key" }).click();
  await expect(page.getByText("Store it now. It is not shown again.")).toBeVisible();
  await hold(page, 2500);

  const gif = await saveGif(page, "demo-dashboard", 960);
  expect(statSync(gif).size).toBeLessThan(4 * 1024 * 1024);
});
