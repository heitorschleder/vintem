import { defineConfig, devices } from "@playwright/test";

/**
 * End-to-end tests against a running stack: `docker compose up --build` from the repo root.
 * DASHBOARD_URL, PAYMENTS_URL and LEDGER_URL override the default compose ports.
 */
export default defineConfig({
  testDir: "e2e",
  fullyParallel: true,
  reporter: [["list"]],
  timeout: 60_000,
  use: {
    baseURL: process.env.DASHBOARD_URL ?? "http://localhost:8412",
    trace: "retain-on-failure",
  },
  projects: [{ name: "chromium", use: { ...devices["Desktop Chrome"] } }],
});
