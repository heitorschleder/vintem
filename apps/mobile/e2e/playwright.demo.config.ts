import { defineConfig } from "@playwright/test";

import { appUrl, webServer } from "./app-server.js";

/**
 * Records the README demo of the wallet app: `npm run demo` writes docs/images/demo-wallet.gif.
 * Same prerequisites as the end-to-end tests (README.md), plus ffmpeg. Not part of `npm test`.
 */
const size = { width: 390, height: 844 };

export default defineConfig({
  testDir: "demo",
  testMatch: "*.demo.ts",
  workers: 1,
  reporter: [["list"]],
  timeout: 120_000,
  expect: { timeout: 15_000 },
  use: {
    baseURL: appUrl,
    browserName: "chromium",
    viewport: size,
    video: { mode: "on", size },
    launchOptions: { slowMo: 150 },
  },
  webServer,
});
