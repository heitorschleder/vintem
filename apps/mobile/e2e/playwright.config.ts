import { defineConfig } from "@playwright/test";

import { appUrl, webServer } from "./app-server.js";

/** End-to-end tests of the web build against a running wallet service (see README.md). */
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
    baseURL: appUrl,
    trace: "retain-on-failure",
    browserName: "chromium",
  },
  projects: [
    { name: "phone", use: { viewport: { width: 390, height: 844 } } },
    { name: "desktop", use: { viewport: { width: 1440, height: 900 } } },
  ],
  webServer,
});
