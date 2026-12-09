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
          Sign in with the e-mail address your account owner invited. API keys are for your servers, not for
          this dashboard.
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
