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
    <html lang="en">
      <body>{children}</body>
    </html>
  );
}
