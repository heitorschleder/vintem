import { existsSync, readFileSync } from "node:fs";
import { fileURLToPath } from "node:url";

import { defineConfig } from "@playwright/test";

/**
 * End-to-end tests of the web build against a running wallet service (see README.md).
 *
 * WALLET_URL  wallet as the browser reaches it (default http://localhost:8412); the app must be
 *             built with the same value: fvm flutter build web --dart-define=WALLET_URL=...
 * APP_PORT    port the built app is served on (default 5555)
 */
const walletUrl = (process.env.WALLET_URL ?? "http://localhost:8412").replace(/\/+$/, "");
const appPort = Number(process.env.APP_PORT ?? 5555);
const webBuild = fileURLToPath(new URL("../build/web", import.meta.url));

// A build made for another wallet URL fails every request with a CORS or connection error;
// say so up front instead.
const mainJs = `${webBuild}/main.dart.js`;
if (!existsSync(mainJs)) {
  throw new Error(`No web build at ${webBuild}. Run: fvm flutter build web --dart-define=WALLET_URL=${walletUrl}`);
}
if (!readFileSync(mainJs, "utf8").includes(walletUrl)) {
  throw new Error(`The web build does not point at ${walletUrl}. Rebuild with --dart-define=WALLET_URL=${walletUrl}`);
}

export default defineConfig({
  testDir: ".",
  // The tests move money between the same two sample holders and compare balances before and
  // after, so they run one at a time.
  workers: 1,
  fullyParallel: false,
  retries: 0,
  reporter: [["list"]],
  timeout: 90_000,
  expect: { timeout: 15_000 },
  use: {
    baseURL: `http://127.0.0.1:${appPort}`,
    trace: "retain-on-failure",
    browserName: "chromium",
  },
  projects: [
    { name: "phone", use: { viewport: { width: 390, height: 844 } } },
    { name: "desktop", use: { viewport: { width: 1440, height: 900 } } },
  ],
  webServer: {
    command: `python3 -m http.server ${appPort} --bind 127.0.0.1 --directory "${webBuild}"`,
    url: `http://127.0.0.1:${appPort}`,
    reuseExistingServer: !process.env.CI,
  },
});
