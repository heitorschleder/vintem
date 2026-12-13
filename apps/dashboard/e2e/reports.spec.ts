import { expect, test } from "@playwright/test";
import { readFile } from "node:fs/promises";
import { capturedCardPayment, createMerchant, freshApprovedCard, payments, PAYMENTS_URL, signIn, signInAs } from "./sandbox";

const DECLINED_CARD = { number: "4000000000000051", expMonth: 12, expYear: 2035, cvc: "123", holderName: "Ana Lima" };

test("reports, list filters and the CSV export read the merchant's own payments", async ({ page, request }) => {
  const key = await createMerchant(request, "Reports merchant");
  await capturedCardPayment(request, key, 10000, "Order 1", freshApprovedCard());
  await capturedCardPayment(request, key, 5000, "Order 2", freshApprovedCard());
  await capturedCardPayment(request, key, 2500, "Order 3", freshApprovedCard());
  await payments(request, key, "POST", "/payments/card", { amountMinor: 9900, currency: "BRL", description: "Order 4", card: DECLINED_CARD });
  const pix = await payments<{ pix: { txid: string } }>(request, key, "POST", "/payments/pix", {
    amountMinor: 4000,
    currency: "BRL",
    description: "Order 5, \"gift\"",
  });
  expect((await request.post(`${PAYMENTS_URL}/sandbox/pix/${pix.pix.txid}/pay`)).ok()).toBeTruthy();

  await signIn(page, key);
  await page.getByRole("link", { name: "Reports" }).click();
  await expect(page.getByRole("heading", { name: "Reports" })).toBeVisible();
  await expect(page.getByRole("link", { name: "Last 30 days" })).toHaveAttribute("aria-current", "page");
  const totals = page.getByRole("region", { name: "Totals for the range" });
  await expect(totals).toContainText("R$ 215,00");
  await expect(totals).toContainText("75%");
  await expect(totals).toContainText("3 of 4 card payments");
  // Each chart has its data as a table for screen readers; the tables carry the exact figures.
  await expect(page.getByRole("table", { name: "Card decline reasons" })).toContainText("Insufficient funds");
  await expect(page.getByRole("table", { name: "Method mix" })).toContainText("R$ 40,00");

  await page.getByRole("link", { name: "Last 7 days" }).click();
  await expect(page).toHaveURL(/\/reports\?from=\d{4}-\d{2}-\d{2}&to=/);
  await expect(totals).toContainText("R$ 215,00");

  await page.goto("/reports?from=2026-12-07&to=2026-12-01");
  await expect(page.getByText("The end date is before the start date. Showing the last 30 days instead.")).toBeVisible();

  await page.goto("/payments");
  await page.getByLabel("Method").selectOption("PIX");
  await page.getByRole("button", { name: "Filter" }).click();
  await expect(page).toHaveURL(/method=PIX/);
  await expect(page.locator("tbody tr")).toHaveCount(1);
  await expect(page.locator("tbody")).toContainText("Order 5");

  const download = page.waitForEvent("download");
  await page.getByRole("link", { name: "Export CSV" }).click();
  const file = await download;
  expect(file.suggestedFilename()).toMatch(/^vintem-payments-all-to-\d{4}-\d{2}-\d{2}\.csv$/);
  const lines = (await readFile(await file.path(), "utf8")).trimEnd().split("\r\n");
  expect(lines[0]).toBe("\uFEFFid;created_at;method;status;amount;captured;refunded;currency;description;card_last4;decline_reason;pix_txid");
  expect(lines).toHaveLength(2);
  expect(lines[1]).toMatch(/;\d{2}\/\d{2}\/\d{4} \d{2}:\d{2}:\d{2};PIX;PAID;40,00;40,00;0,00;BRL;"Order 5, ""gift""";/);
});

test("the theme switch pins dark mode and keeps it after a reload", async ({ page, request }) => {
  const key = await createMerchant(request, "Theme merchant");
  await signIn(page, key);

  await page.getByRole("radio", { name: "Dark" }).check();
  await expect(page.locator("html")).toHaveAttribute("data-color-scheme", "dark");
  await page.reload();
  await expect(page.locator("html")).toHaveAttribute("data-color-scheme", "dark");
  await expect(page.getByRole("radio", { name: "Dark" })).toBeChecked();

  await page.getByRole("radio", { name: "System" }).check();
  await expect(page.locator("html")).not.toHaveAttribute("data-color-scheme", /./);
});

test("the sample merchant's generated history is labelled as sample data", async ({ page }) => {
  // Compose writes weeks of generated payments for Padaria Central on first start (ADR 0024).
  await signInAs(page, "owner@padaria.example", "sandbox-owner-1");
  await expect(page.getByText("Sample data", { exact: true })).toBeVisible();
  await page.getByRole("link", { name: "Reports" }).click();
  await expect(page.getByText(/^Includes sample data generated for the demo: \d{1,2} \w{3} – \d{1,2} \w{3}\.$/)).toBeVisible();
  await expect(page.getByRole("region", { name: "Totals for the range" })).not.toContainText("R$ 0,00");
});
