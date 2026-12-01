import { expect, test } from "@playwright/test";
import { capturedCardPayment, createMerchant, payments, signIn } from "./sandbox";

test("sign in with a wrong key shows an error", async ({ page }) => {
  await page.goto("/payments");
  await expect(page).toHaveURL(/\/login$/);

  await page.getByLabel("API key").fill("vk_test_ThisKeyDoesNotExist0000000000000");
  await page.getByRole("button", { name: "Sign in" }).click();

  await expect(page.getByText("This API key is not valid.")).toBeVisible();
});

test("lists payments and opens one", async ({ page, request }) => {
  const key = await createMerchant(request, "E2E Livraria");
  await payments(request, key, "POST", "/payments/pix", { amountMinor: 4590, currency: "BRL", description: "Order 1001" });
  await capturedCardPayment(request, key, 12000, "Order 1002");

  await signIn(page, key);

  await expect(page.getByText("E2E Livraria")).toBeVisible();
  const nav = page.getByRole("navigation", { name: "Main" });
  await expect(nav.getByRole("link", { name: "Payments" })).toHaveAttribute("aria-current", "page");
  await expect(nav.getByRole("link", { name: "Payments" }).locator("svg")).toHaveCount(1);
  await expect(nav.getByRole("link", { name: "Webhooks" })).not.toHaveAttribute("aria-current");
  const rows = page.getByRole("row");
  await expect(rows.filter({ hasText: "Order 1001" })).toContainText("Awaiting payment");
  await expect(rows.filter({ hasText: "Order 1001" })).toContainText("R$ 45,90");
  await expect(rows.filter({ hasText: "Order 1002" })).toContainText("Captured");
  const today = page.getByRole("region", { name: "Today" });
  await expect(today.getByText("Received today")).toBeVisible();
  await expect(today).toContainText("Card captures and Pix payments");
  await expect(today).toContainText("R$ 120,00");
  await expect(today).toContainText("100%");
  await expect(rows.filter({ hasText: "Order 1001" })).toContainText("Pix");
  // One link per payment for keyboard and screen-reader users; the row's chevron repeats it for the mouse only.
  await expect(rows.filter({ hasText: "Order 1002" }).getByRole("link")).toHaveCount(1);

  await page.getByRole("link", { name: "Order 1002" }).click();
  await expect(page.getByRole("heading", { level: 1 })).toHaveText("Order 1002");
  await expect(page.getByRole("heading", { name: "Refund" })).toBeVisible();
});

test("another merchant's payment is not found", async ({ page, request }) => {
  const other = await createMerchant(request, "E2E other");
  const foreign = await capturedCardPayment(request, other, 5000, "Not yours");
  await signIn(page, await createMerchant(request, "E2E me"));

  await page.goto(`/payments/${foreign}`);

  await expect(page.getByRole("heading", { name: "Payment not found" })).toBeVisible();
});

test("refund submitted twice moves money once", async ({ page, request }) => {
  const key = await createMerchant(request);
  const id = await capturedCardPayment(request, key, 10000, "Order 3001");
  await signIn(page, key);
  await page.goto(`/payments/${id}`);

  await page.getByLabel("Amount (R$)").fill("25,00");
  // Two submissions of the same rendered form: same idempotency key, as a double click or a resent POST.
  await page.locator("form", { has: page.getByLabel("Amount (R$)") }).evaluate((form: HTMLFormElement) => {
    form.requestSubmit();
    form.requestSubmit();
  });

  await expect(page.getByText("Refunded R$ 25,00.")).toBeVisible();
  await expect.poll(async () => (await payments<{ refundedMinor: number }>(request, key, "GET", `/payments/${id}`)).refundedMinor).toBe(2500);
  await page.reload();
  await expect(page.getByText("Partially refunded")).toBeVisible();
  await expect(page.getByText("Up to R$ 75,00")).toBeVisible();
  const history = page.getByRole("region", { name: "History" }).getByRole("listitem");
  await expect(history.filter({ hasText: "Refunded R$ 25,00" })).toHaveCount(1);
  await expect(history.first()).toContainText("Card payment created");
});

test("a refund larger than what is left is refused", async ({ page, request }) => {
  const key = await createMerchant(request);
  const id = await capturedCardPayment(request, key, 1000, "Order 3002");
  await signIn(page, key);
  await page.goto(`/payments/${id}`);

  await page.getByLabel("Amount (R$)").fill("10,01");
  await page.getByRole("button", { name: "Refund" }).click();

  await expect(page.getByText("That is more than this payment has left to capture or refund.")).toBeVisible();
  await expect(page.getByLabel("Amount (R$)")).toHaveValue("10,01");
});

test("refunds again on the same page after a refused one", async ({ page, request }) => {
  const key = await createMerchant(request);
  const id = await capturedCardPayment(request, key, 12000, "Order 3003");
  await signIn(page, key);
  await page.goto(`/payments/${id}`);
  const amount = page.getByLabel("Amount (R$)");
  const refund = page.getByRole("button", { name: "Refund" });

  // No reload between steps: each submit must carry a key the API has not seen with another amount.
  await amount.fill("500,00");
  await refund.click();
  await expect(page.getByText("That is more than this payment has left to capture or refund.")).toBeVisible();

  await amount.fill("10,00");
  await refund.click();
  await expect(page.getByText("Refunded R$ 10,00.")).toBeVisible();
  // The page refreshed in place: new limit, and with it a new idempotency key.
  await expect(page.getByText("Up to R$ 110,00")).toBeVisible();

  await amount.fill("5,00");
  await refund.click();
  await expect(page.getByText("Refunded R$ 5,00.")).toBeVisible();

  await expect
    .poll(async () => {
      const payment = await payments<{ status: string; refundedMinor: number }>(request, key, "GET", `/payments/${id}`);
      return { status: payment.status, refundedMinor: payment.refundedMinor };
    })
    .toEqual({ status: "PARTIALLY_REFUNDED", refundedMinor: 1500 });
});

test("new API key is shown once", async ({ page, request }) => {
  const key = await createMerchant(request);
  await signIn(page, key);
  await page.getByRole("link", { name: "API keys" }).click();

  await page.getByLabel("Label").fill("Checkout server");
  await page.getByRole("button", { name: "Create key" }).click();

  const secret = (await page.locator("code", { hasText: "vk_test_" }).textContent()) ?? "";
  expect(secret).toMatch(/^vk_test_[A-Za-z0-9]{32}$/);
  expect(page.url()).not.toContain(secret);
  await payments(request, secret, "GET", "/merchant");

  await page.reload();
  await expect(page.getByRole("row", { name: /Checkout server/ })).toContainText(`vk_test_…${secret.slice(-4)}`);
  expect(await page.content()).not.toContain(secret);
});

test("revoking the session key signs out", async ({ page, request }) => {
  const first = await createMerchant(request);
  const second = (await payments<{ key: string }>(request, first, "POST", "/api-keys", { label: "Dashboard" })).key;
  await signIn(page, second);
  await page.goto("/api-keys");

  const row = page.getByRole("row", { name: /This session/ });
  await row.getByRole("button", { name: "Revoke Dashboard" }).click();
  await expect(row).toContainText("This signs you out.");
  await row.getByRole("button", { name: "Confirm revoke" }).click();

  await expect(page).toHaveURL(/\/login\?reason=key-revoked$/);
  await expect(page.getByText("You revoked the key this session used.")).toBeVisible();
  await page.goto("/payments");
  await expect(page).toHaveURL(/\/login$/);
});

test("delivery log shows a failed attempt", async ({ page, request }) => {
  const key = await createMerchant(request);
  // Port 9 (discard) is closed on the host: every attempt fails to connect.
  await payments(request, key, "POST", "/webhook-endpoints", { url: "http://host.docker.internal:9/hooks" });
  await payments(request, key, "POST", "/payments/pix", { amountMinor: 1990, currency: "BRL", description: "Order 4001" });
  await signIn(page, key);

  await expect(async () => {
    await page.goto("/webhooks");
    await expect(page.getByRole("row", { name: /payment\.pending/ })).toContainText("Retrying");
  }).toPass({ timeout: 20_000 });

  await page.getByRole("link", { name: "payment.pending" }).click();
  await expect(page.getByRole("heading", { name: /Attempts/ })).toBeVisible();
  await expect(page.getByRole("table")).toContainText("ConnectException");
  await expect(page.locator("pre")).toContainText('"description": "Order 4001"');
  await expect(page.getByRole("button", { name: "Retry now" })).toHaveCount(0);
});

test.describe("key revoked elsewhere", () => {
  async function signedInWithSecondKey(request: import("@playwright/test").APIRequestContext, page: import("@playwright/test").Page) {
    const first = await createMerchant(request);
    const second = await payments<{ id: string; key: string }>(request, first, "POST", "/api-keys", { label: "Dashboard" });
    await signIn(page, second.key);
    return { first, secondId: second.id };
  }

  test("the next page sends the merchant to sign in", async ({ page, request }) => {
    const { first, secondId } = await signedInWithSecondKey(request, page);
    await payments(request, first, "DELETE", `/api-keys/${secondId}`);

    await page.getByRole("link", { name: "Webhooks" }).click();

    await expect(page).toHaveURL(/\/login\?reason=invalid-key$/);
    await expect(page.getByText("Your API key is no longer valid.")).toBeVisible();
    await page.goto("/payments");
    await expect(page).toHaveURL(/\/login$/);
  });

  test("a form submit sends the merchant to sign in and the session is gone", async ({ page, request }) => {
    const { first, secondId } = await signedInWithSecondKey(request, page);
    const id = await capturedCardPayment(request, first, 5000, "Order 5001");
    await page.goto(`/payments/${id}`);
    await payments(request, first, "DELETE", `/api-keys/${secondId}`);

    await page.getByLabel("Amount (R$)").fill("10,00");
    await page.getByRole("button", { name: "Refund" }).click();

    await expect(page).toHaveURL(/\/login\?reason=invalid-key$/);
    await expect(page.getByText("Your API key is no longer valid.")).toBeVisible();
    await signIn(page, first);
  });
});

test("the fifth endpoint's signing secret is shown", async ({ page, request }) => {
  const key = await createMerchant(request);
  for (let port = 1; port <= 4; port++) {
    await payments(request, key, "POST", "/webhook-endpoints", { url: `http://host.docker.internal:${port}/hooks` });
  }
  await signIn(page, key);
  await page.goto("/webhooks");

  await page.getByLabel("Endpoint URL").fill("http://host.docker.internal:5/hooks");
  await page.getByRole("button", { name: "Add endpoint" }).click();

  await expect(page.locator("code", { hasText: "whsec_" })).toBeVisible();
  await expect(page.getByText("You have 5 endpoints, the most allowed.")).toBeVisible();
});

test("deleting an endpoint that is already gone says so", async ({ page, request }) => {
  const key = await createMerchant(request);
  const endpoint = await payments<{ id: string }>(request, key, "POST", "/webhook-endpoints", {
    url: "http://host.docker.internal:9/hooks",
  });
  await signIn(page, key);
  await page.goto("/webhooks");
  await page.getByRole("button", { name: /Delete endpoint/ }).click();
  await payments(request, key, "DELETE", `/webhook-endpoints/${endpoint.id}`);

  await page.getByRole("button", { name: "Confirm delete" }).click();

  await expect(page.getByText("This webhook endpoint was already deleted.")).toBeVisible();
});
