import { expect, test } from "@playwright/test";
import {
  addMember,
  capturedCardPayment,
  createMerchant,
  freshApprovedCard,
  ownerSession,
  payments,
  PAYMENTS_URL,
  signIn,
  signInAs,
} from "./sandbox";

/**
 * Screenshots of every dashboard screen at 390 and 1440 px for design review (PR before/after).
 * Runs only with SCREENSHOTS=1; files go to SHOTS_DIR (default docs/screenshots/dashboard).
 *   SCREENSHOTS=1 SHOTS_DIR=/tmp/before DASHBOARD_URL=http://localhost:8499 npx playwright test screenshots
 */
test.skip(!process.env.SCREENSHOTS, "set SCREENSHOTS=1 to take screenshots");

const DIR = process.env.SHOTS_DIR ?? "../../docs/screenshots/dashboard";
const WIDTHS = [390, 1440] as const;
/** Compose's sample merchant: its Reports show the generated sample history (ADR 0024). */
const SAMPLE_OWNER = { email: "owner@padaria.example", password: "sandbox-owner-1" };

test("every screen at 390 and 1440 px", async ({ page, request }) => {
  test.setTimeout(120_000);
  // Addresses carry the run's time: e-mail addresses are unique across merchants and runs share one stack.
  const run = Date.now().toString(36);
  const key = await createMerchant(request, "Livraria Aurora (sample)", `marta.${run}@aurora.example`);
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
  const openLink = await payments<{ id: string }>(request, key, "POST", "/payment-links", {
    amountMinor: 15990,
    currency: "BRL",
    description: "Box of 3 notebooks, gift wrapped",
    expiresAt: new Date(Date.now() + 7 * 24 * 3_600_000).toISOString(),
  });
  const pixLink = await payments<{ id: string }>(request, key, "POST", "/payment-links", {
    amountMinor: 4990,
    currency: "BRL",
    description: "Poetry reading, 12 Dec",
  });
  expect((await request.post(`${PAYMENTS_URL}/public/payment-links/${pixLink.id}/pix`)).ok()).toBeTruthy();
  const paidLink = await payments<{ id: string }>(request, key, "POST", "/payment-links", {
    amountMinor: 8900,
    currency: "BRL",
    description: "Book club, January",
  });
  const linkCard = await request.post(`${PAYMENTS_URL}/public/payment-links/${paidLink.id}/card`, {
    headers: { "Idempotency-Key": `shots-${run}` },
    data: { card: { number: freshApprovedCard(), expMonth: 12, expYear: 2035, cvc: "123", holderName: "Ana Lima" } },
  });
  expect(linkCard.ok()).toBeTruthy();
  const empty = await createMerchant(request, "Café Ipê (sample)");
  const viewer = await addMember(request, key, "VIEWER", "Caio Lima", `caio.${run}@aurora.example`);
  await payments(request, await ownerSession(request, key), "POST", "/team/invites", {
    email: `rui.${run}@aurora.example`,
    role: "OWNER",
  });

  const screens: Array<{ name: string; path: string; key?: string; sample?: boolean; dark?: boolean }> = [
    { name: "payments", path: "/payments" },
    { name: "payments-filtered", path: "/payments?method=CARD" },
    { name: "reports", path: "/reports", sample: true },
    { name: "reports-dark", path: "/reports", sample: true, dark: true },
    { name: "payments-dark", path: "/payments", dark: true },
    { name: "payment", path: `/payments/${refunded}` },
    { name: "payment-links", path: "/payment-links" },
    { name: "webhooks", path: "/webhooks" },
    { name: "api-keys", path: "/api-keys" },
    { name: "team", path: "/team" },
    { name: "payments-empty", path: "/payments", key: empty },
    { name: "reports-empty", path: "/reports", key: empty },
  ];

  for (const width of WIDTHS) {
    await page.setViewportSize({ width, height: width === 390 ? 844 : 900 });
    await page.context().clearCookies();
    await page.goto("/login");
    await page.screenshot({ path: `${DIR}/login-${width}.png`, fullPage: true });
    for (const [name, id] of [
      ["pay-open", openLink.id],
      ["pay-pix", pixLink.id],
      ["pay-paid", paidLink.id],
    ] as const) {
      await page.goto(`/pay/${id}`);
      await page.screenshot({ path: `${DIR}/${name}-${width}.png`, fullPage: true });
    }
    const invite = await payments<{ token: string }>(request, await ownerSession(request, key), "POST", "/team/invites", {
      email: `bia.${run}.${width}@aurora.example`,
      role: "VIEWER",
    });
    await page.goto(`/invite/${invite.token}`);
    await page.screenshot({ path: `${DIR}/invite-${width}.png`, fullPage: true });
    await signInAs(page, viewer.email, viewer.password);
    await page.goto(`/payments/${refunded}`);
    await page.waitForLoadState("networkidle");
    await page.screenshot({ path: `${DIR}/payment-viewer-${width}.png`, fullPage: true });
    await page.context().clearCookies();
    let signedInAs: string | undefined;
    for (const screen of screens) {
      const as = screen.sample ? "sample" : (screen.key ?? key);
      if (signedInAs !== as) {
        await page.context().clearCookies();
        if (screen.sample) await signInAs(page, SAMPLE_OWNER.email, SAMPLE_OWNER.password);
        else await signIn(page, as);
        signedInAs = as;
      }
      await page.emulateMedia({ colorScheme: screen.dark ? "dark" : "light" });
      await page.goto(screen.path);
      await page.waitForLoadState("networkidle");
      await page.screenshot({ path: `${DIR}/${screen.name}-${width}.png`, fullPage: true });
    }
  }
});
