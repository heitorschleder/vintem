import { colorSchemeScript } from "@heitorschleder/trama";
import type { Metadata } from "next";
import type { ReactNode } from "react";
import "@heitorschleder/trama/styles.css";
import "@heitorschleder/trama/themes/vintem.css";
import "./globals.css";

export const metadata: Metadata = {
  title: { default: "Vintém Dashboard", template: "%s · Vintém Dashboard" },
  description: "Merchant dashboard for the Vintém payments sandbox.",
};

export default function RootLayout({ children }: { children: ReactNode }) {
  return (
    // The head script sets data-color-scheme before React hydrates, so <html> may differ from the server render.
    <html lang="en" suppressHydrationWarning>
      <head>
        <script dangerouslySetInnerHTML={{ __html: colorSchemeScript }} />
      </head>
      <body>{children}</body>
    </html>
  );
}
