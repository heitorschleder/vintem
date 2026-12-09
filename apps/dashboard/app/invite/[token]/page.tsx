import { Notice } from "@heitorschleder/trama";
import type { Metadata } from "next";
import Link from "next/link";
import { Sandbox } from "@/components/Sandbox";
import { VintemBrand } from "@/components/VintemMark";
import { INVITE_GONE, isInviteToken } from "@/lib/invites";
import { ApiError, paymentsFetch } from "@/lib/payments-client";
import { problemMessage } from "@/lib/problems";
import { ROLE_LABELS } from "@/lib/roles";
import type { InvitePreview } from "@/lib/types";
import styles from "../../login/login.module.css";
import { AcceptInviteForm } from "./AcceptInviteForm";

export const metadata: Metadata = { title: "Join a team" };

const ROLE_DESCRIPTIONS = {
  OWNER: "You will see and change payments, API keys, webhooks and the team.",
  VIEWER: "You will see payments, API keys, webhooks and the team, without changing them.",
} as const;

/** The invite is the credential: the page shows who invited whom only to someone holding the link. */
async function loadInvite(token: string): Promise<InvitePreview | string> {
  if (!isInviteToken(token)) return INVITE_GONE;
  try {
    return await paymentsFetch<InvitePreview>(null, `/invites/${token}`);
  } catch (error) {
    if (error instanceof ApiError) return error.status === 404 ? INVITE_GONE : problemMessage(error);
    throw error;
  }
}

export default async function InvitePage({ params }: { params: Promise<{ token: string }> }) {
  const { token } = await params;
  const invite = await loadInvite(token);
  return (
    <main className={styles.page}>
      <div className={styles.panel}>
        <div className={styles.brand}>
          <VintemBrand />
          <Sandbox />
        </div>
        {typeof invite === "string" ? (
          <>
            <h1>Join a team</h1>
            <Notice tone="error">{invite}</Notice>
            <p className={styles.intro}>
              Already have an account? <Link href="/login">Sign in</Link>.
            </p>
          </>
        ) : (
          <>
            <h1>Join {invite.merchantName}</h1>
            <p className={styles.intro}>
              You are invited as {ROLE_LABELS[invite.role].toLowerCase()}. {ROLE_DESCRIPTIONS[invite.role]}
            </p>
            <AcceptInviteForm token={token} email={invite.email} />
          </>
        )}
      </div>
    </main>
  );
}
