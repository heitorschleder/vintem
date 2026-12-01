import { Notice } from "@heitorschleder/trama";
import { Sandbox } from "@/components/Sandbox";
import { VintemBrand } from "@/components/VintemMark";
import type { Metadata } from "next";
import { isSignInReason, SIGN_IN_REASONS } from "@/lib/session";
import { SignInForm } from "./SignInForm";
import styles from "./login.module.css";

export const metadata: Metadata = { title: "Sign in" };

export default async function LoginPage({ searchParams }: { searchParams: Promise<{ reason?: string }> }) {
  const { reason } = await searchParams;
  return (
    <main className={styles.page}>
      <div className={styles.panel}>
        <div className={styles.brand}>
          <VintemBrand />
          <Sandbox />
        </div>
        <h1>Sign in to your dashboard</h1>
        <p className={styles.intro}>
          Use one of your merchant API keys. The dashboard keeps it in a server-side session cookie; your browser
          scripts never see it.
        </p>
        {isSignInReason(reason) && (
          <div className="gap-bottom">
            <Notice tone={reason === "signed-out" ? "info" : "error"}>{SIGN_IN_REASONS[reason]}</Notice>
          </div>
        )}
        <SignInForm />
      </div>
    </main>
  );
}
