import { execFileSync } from "node:child_process";
import { mkdtempSync, statSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { fileURLToPath } from "node:url";

import { expect, test, type Page } from "@playwright/test";

import { ana, balanceOnScreen, bruno, enter, newestLine, openTab, shown, signIn } from "../helpers.js";

const repoRoot = fileURLToPath(new URL("../../../..", import.meta.url));

/** Holds the current screen long enough for a viewer to read it. */
const hold = (page: Page, ms = 1500) => page.waitForTimeout(ms);

test("records Ana sending Pix to Bruno", async ({ page }) => {
  await page.goto("/");
  await expect(page.getByRole("button", { name: "Sign in" })).toBeVisible();
  await hold(page, 1000);

  await signIn(page, ana.cpf);
  await expect(page.getByRole("heading", { name: ana.name })).toBeVisible();
  const before = await balanceOnScreen(page);
  await hold(page, 2000);

  await page.getByRole("button", { name: "Send Pix" }).click();
  await enter(page.getByRole("textbox", { name: "Pix key or copy-and-paste code" }), bruno.email);
  await hold(page, 800);
  await page.getByRole("button", { name: "Continue" }).click();
  await expect(page.getByRole("heading", { name: "Confirm Pix" })).toBeVisible();
  await enter(page.getByRole("textbox", { name: "Amount" }), "1234", "12,34");
  await hold(page, 1200);
  await page.getByRole("button", { name: "Send R$ 12,34" }).click();

  await expect(page.getByRole("heading", { name: "Pix sent" })).toBeVisible();
  await expect(shown(page, bruno.name)).toBeVisible();
  await hold(page, 2000);

  await page.getByRole("button", { name: "Done" }).click();
  await expect(newestLine(page)).toHaveText(/^Pix sent, Pix sent, Bruno Souza, money out, R\$ 12,34, /);
  expect(await balanceOnScreen(page)).toBe(before - 1234);
  await hold(page, 2000);

  await openTab(page, "Statement");
  await expect(newestLine(page)).toBeVisible();
  await hold(page, 1500);
  await openTab(page, "Keys");
  await expect(page.getByRole("heading", { name: "Your Pix keys" })).toBeVisible();
  await hold(page, 1500);
  await openTab(page, "Home");
  await page.getByRole("button", { name: "Receive", exact: true }).click();
  await expect(shown(page, "Create code")).toBeVisible();
  await hold(page, 2000);

  const video = page.video();
  if (!video) throw new Error("No video for this page: run with playwright.demo.config.ts");
  await page.close();
  const webm = join(mkdtempSync(join(tmpdir(), "vintem-demo-")), "demo-wallet.webm");
  await video.saveAs(webm);
  const gif = join(repoRoot, "docs", "images", "demo-wallet.gif");
  execFileSync("bash", [join(repoRoot, "scripts", "demo-gif.sh"), webm, gif, "390", "10"], { stdio: "inherit" });
  expect(statSync(gif).size).toBeLessThan(4 * 1024 * 1024);
});
