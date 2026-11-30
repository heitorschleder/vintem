import { existsSync, readFileSync } from "node:fs";
import { fileURLToPath } from "node:url";

/**
 * The Flutter web build, served for Playwright. Shared by the end-to-end config and the demo config.
 *
 * WALLET_URL  wallet as the browser reaches it (default http://localhost:8413); the app must be
 *             built with the same value: fvm flutter build web --dart-define=WALLET_URL=...
 * APP_PORT    port the built app is served on (default 5555)
 */
const walletUrl = (process.env.WALLET_URL ?? "http://localhost:8413").replace(/\/+$/, "");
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

export const appUrl = `http://127.0.0.1:${appPort}`;

export const webServer = {
  command: `python3 -m http.server ${appPort} --bind 127.0.0.1 --directory "${webBuild}"`,
  url: appUrl,
  reuseExistingServer: !process.env.CI,
};
