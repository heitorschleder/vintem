import { expect, test } from "@playwright/test";
import { capturedCardPayment, createMerchant, PASSWORD, signIn, signInAs } from "./sandbox";

test("an owner invites a viewer, who joins and only reads", async ({ page, browser, request }) => {
  const key = await createMerchant(request, "E2E Mercado");
  const id = await capturedCardPayment(request, key, 8000, "Order 6001");
  await signIn(page, key);
  await page.getByRole("link", { name: "Team" }).click();
  await expect(page.getByRole("row", { name: /Marta Souza/ })).toContainText("You");

  const email = `viewer-${Date.now()}@example.com`;
  await page.getByLabel("E-mail address").fill(email);
  await page.getByLabel("Role").selectOption("VIEWER");
  await page.getByRole("button", { name: "Create invite link" }).click();
  const link = (await page.locator("code", { hasText: "/invite/vi_" }).textContent()) ?? "";
  expect(link).toMatch(/\/invite\/vi_[A-Za-z0-9_-]{43}$/);
  expect(page.url()).not.toContain("vi_");
  await page.reload();
  await expect(page.getByRole("row", { name: new RegExp(email) })).toContainText("Viewer");
  expect(await page.content()).not.toContain(link);

  const invitee = await browser.newContext();
  const viewer = await invitee.newPage();
  await viewer.goto(link);
  await expect(viewer.getByRole("heading", { name: "Join E2E Mercado" })).toBeVisible();
  await expect(viewer.getByLabel("E-mail address")).toHaveValue(email);
  await viewer.getByLabel("Your name").fill("Caio Lima");
  await viewer.getByLabel("Password").fill(PASSWORD);
  await viewer.getByRole("button", { name: "Join and sign in" }).click();
  await expect(viewer).toHaveURL(/\/payments$/);
  await expect(viewer.getByText("Viewer · E2E Mercado")).toBeVisible();

  await viewer.goto(`/payments/${id}`);
  await expect(viewer.getByText("You have viewer access. Only owners can capture, void or refund payments.")).toBeVisible();
  await expect(viewer.getByRole("button", { name: "Refund" })).toHaveCount(0);
  await viewer.goto("/api-keys");
  await expect(viewer.getByRole("button", { name: "Create key" })).toHaveCount(0);

  await viewer.goto(link);
  await expect(viewer.getByText("This invite link is not valid or has expired.")).toBeVisible();

  await page.reload();
  const row = page.getByRole("row", { name: /Caio Lima/ });
  await row.getByRole("button", { name: "Remove Caio Lima" }).click();
  await row.getByRole("button", { name: "Confirm remove" }).click();
  await expect(page.getByRole("row", { name: /Caio Lima/ })).toHaveCount(0);

  await viewer.goto("/payments");
  await expect(viewer).toHaveURL(/\/login\?reason=session-ended$/);
  await invitee.close();
});

test("the only owner has no remove button and a revoked invite stops working", async ({ page, request }) => {
  const key = await createMerchant(request);
  await signIn(page, key);
  await page.goto("/team");
  await expect(page.getByRole("button", { name: /^Remove/ })).toHaveCount(0);

  await page.getByLabel("E-mail address").fill(`later-${Date.now()}@example.com`);
  await page.getByRole("button", { name: "Create invite link" }).click();
  const link = (await page.locator("code", { hasText: "/invite/vi_" }).textContent()) ?? "";
  await page.reload();
  await page.getByRole("button", { name: /Revoke the invite/ }).click();
  await page.getByRole("button", { name: "Confirm revoke" }).click();
  await expect(page.getByText("No pending invites")).toBeVisible();

  await page.goto(link);
  await expect(page.getByText("This invite link is not valid or has expired.")).toBeVisible();
});

test("the sample viewer signs in", async ({ page }) => {
  await signInAs(page, "viewer@padaria.example", "sandbox-viewer-1");

  await expect(page.getByText("Viewer · Padaria Central (sample)")).toBeVisible();
});
