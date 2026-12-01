import { expect, test } from "@playwright/test";
import { capturedCardPayment, createMerchant, freshApprovedCard, payments, PAYMENTS_URL, signIn } from "./sandbox";

/**
 * Screenshots of every dashboard screen at 390 and 1440 px for design review (PR before/after).
 * Runs only with SCREENSHOTS=1; files go to SHOTS_DIR (default docs/screenshots/dashboard).
 *   SCREENSHOTS=1 SHOTS_DIR=/tmp/before DASHBOARD_URL=http://localhost:8499 npx playwright test screenshots
 */
test.skip(!process.env.SCREENSHOTS, "set SCREENSHOTS=1 to take screenshots");

const DIR = process.env.SHOTS_DIR ?? "../../docs/screenshots/dashboard";
const WIDTHS = [390, 1440] as const;

test("every screen at 390 and 1440 px", async ({ page, request }) => {
  test.setTimeout(120_000);
  const key = await createMerchant(request, "Livraria Aurora (sample)");
  await payments(request, key, "POST", "/webhook-endpoints", { url: "http://host.docker.internal:9/hooks" });
  await payments(request, key, "POST", "/payments/pix", { amountMinor: 4590, currency: "BRL", description: "Order 2041" });
  const paid = await payments<{ pix: { txid: string } }>(request, key, "POST", "/payments/pix", {
    amountMinor: 8900,
    currency: "BRL",
    description: "Order 2042",
  });
  expect((await request.post(`${PAYMENTS_URL}/sandbox/pix/${paid.pix.txid}/pay`)).ok()).toBeTruthy();
  const refunded = await capturedCardPayment(request, key, 12000, "Order 2043", freshApprovedCard());
  await payments(request, key, "POST", `/payments/${refunded}/refunds`, { amountMinor: 2000 });
  await payments(request, key, "POST", "/payments/card", {
    amountMinor: 21000,
    currency: "BRL",
    description: "Order 2045",
    card: { number: "4000000000070005", expMonth: 12, expYear: 2035, cvc: "123", holderName: "Ana Lima" },
  });
  const empty = await createMerchant(request, "Café Ipê (sample)");

  const screens: Array<{ name: string; path: string; key?: string }> = [
    { name: "payments", path: "/payments" },
    { name: "payment", path: `/payments/${refunded}` },
    { name: "webhooks", path: "/webhooks" },
    { name: "api-keys", path: "/api-keys" },
    { name: "payments-empty", path: "/payments", key: empty },
  ];

  for (const width of WIDTHS) {
    await page.setViewportSize({ width, height: width === 390 ? 844 : 900 });
    await page.context().clearCookies();
    await page.goto("/login");
    await page.screenshot({ path: `${DIR}/login-${width}.png`, fullPage: true });
    let signedInAs: string | undefined;
    for (const screen of screens) {
      const as = screen.key ?? key;
      if (signedInAs !== as) {
        await page.context().clearCookies();
        await signIn(page, as);
        signedInAs = as;
      }
      await page.goto(screen.path);
      await page.waitForLoadState("networkidle");
      await page.screenshot({ path: `${DIR}/${screen.name}-${width}.png`, fullPage: true });
    }
  }
});
