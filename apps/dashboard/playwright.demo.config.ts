import { defineConfig } from "@playwright/test";

/**
 * Records the README demo against a running stack (`docker compose up --build` from the repo root):
 * `npm run demo` writes docs/images/demo-dashboard.gif. Needs ffmpeg. Not part of `npm run e2e`.
 */
const size = { width: 1280, height: 720 };

export default defineConfig({
  testDir: "demo",
  testMatch: "*.demo.ts",
  workers: 1,
  reporter: [["list"]],
  timeout: 120_000,
  use: {
    baseURL: process.env.DASHBOARD_URL ?? "http://localhost:8412",
    browserName: "chromium",
    viewport: size,
    video: { mode: "on", size },
    launchOptions: { slowMo: 250 },
  },
});
