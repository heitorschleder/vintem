import { expect, type APIRequestContext, type Locator, type Page } from "@playwright/test";

/* Helpers shared by the end-to-end suite (wallet.spec.ts) and the recorded demo (demo/). */

export const walletUrl = (process.env.WALLET_URL ?? "http://localhost:8413").replace(/\/+$/, "");
export const paymentsUrl = (process.env.PAYMENTS_URL ?? "http://localhost:8411").replace(/\/+$/, "");
/** The sample merchant's API key (sandbox data, in the repo README). */
export const merchantKey = "vk_test_SamplePadariaCentralSandbox00001";
export const merchantName = "Padaria Central (sample)";
export const password = "vintem-sandbox";
export const ana = { cpf: "52998224725", name: "Ana Lima" };
export const bruno = { cpf: "11144477735", name: "Bruno Souza", email: "bruno.souza@example.com" };

/**
 * Types into a Flutter text field. Flutter swaps in its own editing element when the field takes
 * focus and drops keys sent before that, so type, compare what the field shows, and repeat.
 * `shows` is the formatted value where the field reformats input (amounts).
 */
export async function enter(field: Locator, text: string, shows = text) {
  await expect(async () => {
    await field.click();
    await field.press("ControlOrMeta+a");
    await field.press("Backspace");
    await field.pressSequentially(text, { delay: 10 });
    await expect(field).toHaveValue(shows, { timeout: 1_000 });
  }).toPass({ timeout: 20_000 });
}

export async function signIn(page: Page, cpf: string, pass = password) {
  await enter(page.getByRole("textbox", { name: "CPF" }), cpf);
  await enter(page.getByRole("textbox", { name: "Password" }), pass);
  await page.getByRole("button", { name: "Sign in" }).click();
}

/** Centavos as the amount field shows them: 123456 -> "1.234,56". */
export const amountText = (minor: number) =>
  `${Math.floor(minor / 100).toLocaleString("pt-BR")},${String(minor % 100).padStart(2, "0")}`;

/** Reais in pt-BR format ("R$ 1.475,32") to centavos. */
export function centavos(text: string): number {
  const match = text.match(/R\$\s*([\d.]+),(\d{2})/);
  if (!match) throw new Error(`No amount in "${text}"`);
  return Number(match[1].replaceAll(".", "")) * 100 + Number(match[2]);
}

export async function balanceOnScreen(page: Page): Promise<number> {
  // The balance card reads as one line, "Balance, R$ 1.500,00".
  const balance = shown(page, /^Balance, R\$/);
  await expect(balance).toBeVisible();
  return centavos((await balance.getAttribute("aria-label")) ?? (await balance.textContent()) ?? "");
}

/** Balance straight from the wallet API, for a holder who is not on screen. */
export async function balanceFromApi(request: APIRequestContext, cpf: string): Promise<number> {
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
export const shown = (page: Page, text: string | RegExp) => page.getByText(text).or(page.getByLabel(text)).first();

/** The newest statement line (rows are labelled "kind, title, counterparty, money in|out, amount, time"). */
export const newestLine = (page: Page) => page.getByText(/, money (in|out), R\$/).first();

/** Opens a tab of the signed-in app (bottom bar on phones, rail on wide windows). */
export async function openTab(page: Page, name: "Home" | "Statement" | "Keys") {
  await page.getByRole("tab", { name: new RegExp(`^${name}`) }).click();
  // Leave the pointer over the content, so the destination's hover tooltip does not stay up.
  const size = page.viewportSize();
  if (size) await page.mouse.move(size.width / 2, size.height / 2);
}
