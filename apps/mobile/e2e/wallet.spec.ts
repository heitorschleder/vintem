import { mkdirSync } from "node:fs";

import { expect, test, type APIRequestContext, type Locator, type Page } from "@playwright/test";

/*
 * The digital account app (Flutter web build) against the real wallet service from compose.
 * Assertions compare balances before and after, so the suite runs on fresh or used data and can
 * run again. States the running stack cannot produce on demand (statement down, a 503 on a
 * transfer, an expired session) answer single requests with page.route; everything else is real.
 * Every screen is saved to screenshots/<screen>-<viewport width>.png for review.
 */

const walletUrl = (process.env.WALLET_URL ?? "http://localhost:8413").replace(/\/+$/, "");
const password = "vintem-sandbox";
const ana = { cpf: "52998224725", name: "Ana Lima" };
const bruno = { cpf: "11144477735", name: "Bruno Souza", email: "bruno.souza@example.com" };
// Check-digit valid but owned by no holder: a failed sign-in that counts against nobody's lockout.
const unknownCpf = "39053344705";

const screenshots = new URL("./screenshots/", import.meta.url);
mkdirSync(screenshots, { recursive: true });

async function shot(page: Page, screen: string) {
  // Let the page transition and the frame after the last semantics update settle.
  await page.waitForTimeout(600);
  const width = page.viewportSize()?.width;
  await page.screenshot({ path: new URL(`${screen}-${width}.png`, screenshots).pathname });
}

/**
 * Types into a Flutter text field. Flutter swaps in its own editing element when the field takes
 * focus and drops keys sent before that, so type, compare what the field shows, and repeat.
 * `shows` is the formatted value where the field reformats input (amounts).
 */
async function enter(field: Locator, text: string, shows = text) {
  await expect(async () => {
    await field.click();
    await field.press("ControlOrMeta+a");
    await field.press("Backspace");
    await field.pressSequentially(text, { delay: 10 });
    await expect(field).toHaveValue(shows, { timeout: 1_000 });
  }).toPass({ timeout: 20_000 });
}

async function signIn(page: Page, cpf: string, pass = password) {
  await enter(page.getByRole("textbox", { name: "CPF" }), cpf);
  await enter(page.getByRole("textbox", { name: "Password" }), pass);
  await page.getByRole("button", { name: "Sign in" }).click();
}

/** Centavos as the amount field shows them: 123456 -> "1.234,56". */
const amountText = (minor: number) =>
  `${Math.floor(minor / 100).toLocaleString("pt-BR")},${String(minor % 100).padStart(2, "0")}`;

/** Reais in pt-BR format ("R$ 1.475,32") to centavos. */
function centavos(text: string): number {
  const match = text.match(/R\$\s*([\d.]+),(\d{2})/);
  if (!match) throw new Error(`No amount in "${text}"`);
  return Number(match[1].replaceAll(".", "")) * 100 + Number(match[2]);
}

async function balanceOnScreen(page: Page): Promise<number> {
  const balance = page.getByRole("group", { name: /^Balance R\$/ });
  await expect(balance).toBeVisible();
  return centavos((await balance.getAttribute("aria-label")) ?? "");
}

/** Balance straight from the wallet API, for a holder who is not on screen. */
async function balanceFromApi(request: APIRequestContext, cpf: string): Promise<number> {
  const session = await request.post(`${walletUrl}/sessions`, { data: { document: cpf, password } });
  expect(session.status()).toBe(201);
  const { token } = await session.json();
  const headers = { Authorization: `Bearer ${token}` };
  const me = await request.get(`${walletUrl}/me`, { headers });
  const { balanceMinor } = await me.json();
  await request.delete(`${walletUrl}/sessions/current`, { headers });
  return balanceMinor as number;
}

/**
 * Text on screen. Flutter puts plain text either in its own semantics node or into the label of
 * the enclosing group, so look in both.
 */
const shown = (page: Page, text: string | RegExp) => page.getByText(text).or(page.getByLabel(text)).first();

/** The newest statement line (rows are labelled "title, counterparty, money in|out, amount, time"). */
const newestLine = (page: Page) => page.getByText(/, money (in|out), R\$/).first();

/** Answers a wallet call with a problem, as if the service had returned it. */
function problemResponse(status: number, slug: string, detail: string) {
  return {
    status,
    contentType: "application/problem+json",
    headers: { "Access-Control-Allow-Origin": "*", "Access-Control-Expose-Headers": "Retry-After", "Retry-After": "2" },
    body: JSON.stringify({ type: `https://vintem.dev/problems/${slug}`, title: slug, status, detail }),
  };
}

test("Ana sends a Pix to Bruno by key and Bruno sees it", async ({ page, request }) => {
  const brunoBefore = await balanceFromApi(request, bruno.cpf);

  await page.goto("/");
  await expect(page.getByRole("button", { name: "Sign in" })).toBeVisible();
  await expect(shown(page, /Sandbox/)).toBeVisible();
  await shot(page, "01-sign-in");

  await page.getByRole("button", { name: "Sign in" }).click();
  await expect(shown(page, "Enter the 11 digits of your CPF.")).toBeVisible();
  await shot(page, "02-sign-in-validation");

  await signIn(page, unknownCpf, "wrong-password");
  await expect(shown(page, "CPF or password is incorrect.")).toBeVisible();
  await shot(page, "03-sign-in-error");

  await signIn(page, ana.cpf);
  await expect(page.getByRole("heading", { name: ana.name })).toBeVisible();
  const anaBefore = await balanceOnScreen(page);
  await expect(newestLine(page)).toBeVisible();
  await shot(page, "04-home");

  await page.getByRole("button", { name: "Send Pix" }).click();
  const recipient = page.getByRole("textbox", { name: "Pix key or copy-and-paste code" });
  await expect(recipient).toBeVisible();
  await shot(page, "05-send");

  await enter(recipient, "nobody@example.com");
  await page.getByRole("button", { name: "Continue" }).click();
  await expect(shown(page, "No Vintém account has this key.")).toBeVisible();
  await shot(page, "06-send-key-not-found");

  await enter(recipient, bruno.email);
  await page.getByRole("button", { name: "Continue" }).click();
  await expect(page.getByRole("heading", { name: "Confirm Pix" })).toBeVisible();
  await expect(shown(page, bruno.name)).toBeVisible();
  const amount = page.getByRole("textbox", { name: "Amount" });

  // More than Ana has (but under the per-Pix limit): a real 422, no money moves.
  await enter(amount, String(anaBefore + 100_00), amountText(anaBefore + 100_00));
  await page.getByRole("button", { name: /^Send R\$/ }).click();
  await expect(shown(page, "Not enough balance.")).toBeVisible();
  await shot(page, "08-confirm-insufficient-balance");

  await enter(amount, "1234", "12,34");
  await enter(page.getByRole("textbox", { name: "Description (optional)" }), "Lunch");
  const send = page.getByRole("button", { name: "Send R$ 12,34" });
  await expect(send).toBeVisible();
  await shot(page, "07-confirm");

  await send.click();
  await expect(page.getByRole("heading", { name: "Pix sent" })).toBeVisible();
  await expect(shown(page, "R$ 12,34")).toBeVisible();
  await expect(shown(page, bruno.name)).toBeVisible();
  await shot(page, "10-receipt");

  await page.getByRole("button", { name: "Done" }).click();
  await expect(newestLine(page)).toHaveText(/^Pix sent, Bruno Souza, money out, R\$ 12,34, /);
  expect(await balanceOnScreen(page)).toBe(anaBefore - 1234);

  await page.getByRole("button", { name: "Sign out" }).click();
  await signIn(page, bruno.cpf);
  await expect(page.getByRole("heading", { name: bruno.name })).toBeVisible();
  await expect(newestLine(page)).toHaveText(/^Pix received, Ana Lima, money in, R\$ 12,34, /);
  expect(await balanceOnScreen(page)).toBe(brunoBefore + 1234);
  await shot(page, "11-home-recipient");
});

test("Receive shows the keys and makes a code with a QR and copy-and-paste text", async ({ page, context }) => {
  await context.grantPermissions(["clipboard-read", "clipboard-write"]);
  await page.goto("/");
  await signIn(page, ana.cpf);
  await page.getByRole("button", { name: "Receive" }).click();
  await expect(page.getByRole("heading", { name: "Your Pix keys" })).toBeVisible();
  await expect(shown(page, "ana.lima@example.com")).toBeVisible();
  await shot(page, "12-receive");

  await enter(page.getByRole("textbox", { name: "Amount (optional)" }), "2500", "25,00");
  await page.getByRole("button", { name: "Create code" }).click();
  await expect(shown(page, "Pix QR code")).toBeVisible();
  await expect(shown(page, /000201/)).toBeVisible();
  await expect(shown(page, "R$ 25,00")).toBeVisible();
  await shot(page, "13-receive-code");

  await page.getByRole("button", { name: "Copy Pix code" }).click();
  await expect(shown(page, "Pix code copied.")).toBeVisible();
  const code: string = await page.evaluate(() => navigator.clipboard.readText());
  // A BR Code for Ana's random key (the default) with the amount (tag 54, "25.00").
  expect(code).toMatch(/^000201/);
  expect(code).toContain("3f1c2b4e-8a6d-4e0f-9b7a-2c5d8e1f4a60");
  expect(code).toContain("540525.00");

  // The same code pasted into Send is read back by the wallet. Paying it would be a self-transfer,
  // so stop at the confirm screen: recipient from the code, amount locked.
  await page.getByRole("button", { name: "Back" }).click();
  await page.getByRole("button", { name: "Send Pix" }).click();
  await enter(page.getByRole("textbox", { name: "Pix key or copy-and-paste code" }), code);
  await page.getByRole("button", { name: "Continue" }).click();
  await expect(page.getByRole("heading", { name: "Confirm Pix" })).toBeVisible();
  await expect(shown(page, ana.name)).toBeVisible();
  await expect(shown(page, "Set by the Pix code")).toBeVisible();
  await expect(page.getByRole("button", { name: "Send R$ 25,00" })).toBeVisible();
  await shot(page, "07b-confirm-from-code");
});

test("Failure states: statement down, no movements, unconfirmed transfer, ended session", async ({ page }) => {
  // Statement down on first load: the error with a retry, nothing else.
  await page.route("**/me/statement**", (route) => route.abort("connectionrefused"));
  await page.goto("/");
  await signIn(page, ana.cpf);
  await expect(shown(page, "Can't reach the wallet service. Check your connection and try again.")).toBeVisible();
  await expect(page.getByRole("button", { name: "Try again" })).toBeVisible();
  await shot(page, "14-home-error");

  // A holder without movements.
  await page.unroute("**/me/statement**");
  await page.route("**/me/statement**", (route) =>
    route.fulfill({ status: 200, headers: { "Access-Control-Allow-Origin": "*" }, json: { items: [], nextBefore: null } }),
  );
  await page.getByRole("button", { name: "Try again" }).click();
  await expect(shown(page, "No movements yet. Pix you send or receive appears here.")).toBeVisible();
  await shot(page, "15-home-empty");
  await page.unroute("**/me/statement**");

  // The first transfer attempt gets a 503 (the wallet never sees it); the retry goes through to the
  // real wallet with the same Idempotency-Key.
  const idempotencyKeys: string[] = [];
  await page.route("**/pix/transfers", (route) => {
    if (route.request().method() !== "POST") return route.fallback();
    idempotencyKeys.push(route.request().headers()["idempotency-key"]);
    return idempotencyKeys.length === 1
      ? route.fulfill(problemResponse(503, "ledger-unavailable", "The ledger is not responding."))
      : route.fallback();
  });
  await page.getByRole("button", { name: "Send Pix" }).click();
  await enter(page.getByRole("textbox", { name: "Pix key or copy-and-paste code" }), bruno.email);
  await page.getByRole("button", { name: "Continue" }).click();
  await enter(page.getByRole("textbox", { name: "Amount" }), "1234", "12,34");
  await page.getByRole("button", { name: "Send R$ 12,34" }).click();
  await expect(shown(page, "The transfer is not confirmed yet. Try again; it will not be sent twice.")).toBeVisible();
  await expect(page.getByRole("button", { name: "Try again" })).toBeVisible();
  await shot(page, "09-confirm-unconfirmed");

  // Leaving now could lead to sending the same Pix again under a new key: the app asks first.
  await page.getByRole("button", { name: "Back" }).click();
  await expect(shown(page, "Leave without confirmation?")).toBeVisible();
  await expect(shown(page, /may still complete/)).toBeVisible();
  await shot(page, "09b-confirm-leave");
  await page.getByRole("button", { name: "Stay" }).click();
  await expect(page.getByRole("heading", { name: "Confirm Pix" })).toBeVisible();

  await page.getByRole("button", { name: "Try again" }).click();
  await expect(page.getByRole("heading", { name: "Pix sent" })).toBeVisible();
  expect(idempotencyKeys).toHaveLength(2);
  expect(idempotencyKeys[1]).toBe(idempotencyKeys[0]);
  await page.unroute("**/pix/transfers");

  // A transfer the wallet has not confirmed yet is listed above the statement as processing.
  const pendingTransfer = {
    id: "0b6f1c1e-0000-4000-8000-0000000000aa",
    status: "PENDING",
    amountMinor: 4000,
    currency: "BRL",
    description: null,
    recipient: { name: bruno.name, maskedDocument: "***.444.777-**", key: bruno.email },
    createdAt: new Date().toISOString(),
    completedAt: null,
  };
  await page.route("**/pix/transfers?status=PENDING", (route) =>
    route.fulfill({ status: 200, headers: { "Access-Control-Allow-Origin": "*" }, json: { items: [pendingTransfer] } }),
  );
  await page.getByRole("button", { name: "Done" }).click();
  await expect(page.getByRole("button", { name: "Send Pix" })).toBeVisible();
  await expect(shown(page, /^Pix to Bruno Souza, processing, money out, R\$ 40,00/)).toBeVisible();
  await shot(page, "17-home-processing");
  await page.unroute("**/pix/transfers?status=PENDING");

  // The session is no longer valid when home loads: back to sign-in with a message.
  await page.route("**/me", (route) => route.fulfill(problemResponse(401, "unauthenticated", "Session expired.")));
  await page.reload();
  await signIn(page, ana.cpf);
  await expect(shown(page, "Your session ended. Sign in again.")).toBeVisible();
  await shot(page, "16-sign-in-session-ended");
});
