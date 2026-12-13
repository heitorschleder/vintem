import { CopyButton, Icon, Notice, formatMinor } from "@heitorschleder/trama";
import { CircleCheck, CreditCard, Hourglass, QrCode as QrIcon, TimerOff } from "lucide-react";
import type { Metadata } from "next";
import { notFound } from "next/navigation";
import { randomUUID } from "node:crypto";
import { QrCode } from "@/components/QrCode";
import { Sandbox } from "@/components/Sandbox";
import { VintemBrand } from "@/components/VintemMark";
import { formatDateTime } from "@/lib/dates";
import { linkState } from "@/lib/links";
import { isUuid } from "@/lib/ids";
import { ApiError, paymentsFetch } from "@/lib/payments-client";
import { problemMessage } from "@/lib/problems";
import type { PublicPaymentLink } from "@/lib/types";
import { AutoRefresh } from "./AutoRefresh";
import { CardForm } from "./CardForm";
import { ShowPixForm } from "./ShowPixForm";
import styles from "./pay.module.css";

export const metadata: Metadata = { title: "Pay", robots: { index: false } };

async function load(id: string): Promise<PublicPaymentLink | string> {
  if (!isUuid(id)) notFound();
  try {
    return await paymentsFetch<PublicPaymentLink>(null, `/public/payment-links/${id}`);
  } catch (error) {
    if (error instanceof ApiError) {
      if (error.status === 404) notFound();
      return problemMessage(error);
    }
    throw error;
  }
}

/** The page a buyer opens from a payment link. Anyone with the URL sees it; it needs no sign-in. */
export default async function PayPage({ params }: { params: Promise<{ id: string }> }) {
  const { id } = await params;
  const link = await load(id);
  return (
    <main className={styles.page}>
      <div className={styles.panel}>
        <div className={styles.brand}>
          <VintemBrand />
          <Sandbox />
        </div>
        {typeof link === "string" ? (
          <>
            <h1 className={styles.title}>Payment</h1>
            <Notice tone="error">{link}</Notice>
          </>
        ) : (
          <LinkBody link={link} />
        )}
      </div>
    </main>
  );
}

function LinkBody({ link }: { link: PublicPaymentLink }) {
  const amount = formatMinor(link.amountMinor, link.currency);
  const state = linkState(link);
  return (
    <>
      <p className={styles.payee}>Payment to {link.merchantName}</p>
      <h1 className={styles.title}>{link.description}</h1>
      <p className={`tr-num ${styles.amount}`}>{amount}</p>

      {state === "paid" && (
        <Notice tone="success">
          <span className={styles.noticeLine}>
            <Icon icon={CircleCheck} />
            <span>Paid{link.paidAt ? ` on ${formatDateTime(link.paidAt)}` : ""}. Nothing else to do.</span>
          </span>
        </Notice>
      )}

      {state === "expired" && (
        <Notice tone="info">
          <span className={styles.noticeLine}>
            <Icon icon={TimerOff} />
            <span>
              This link expired{link.expiresAt ? ` on ${formatDateTime(link.expiresAt)}` : ""}. Ask {link.merchantName}{" "}
              for a new one.
            </span>
          </span>
        </Notice>
      )}

      {state === "processing" && (
        <Notice tone="info">
          <span className={styles.noticeLine} role="status">
            <Icon icon={Hourglass} />
            <span>A payment of this link is being confirmed. This page updates when it is; there is nothing else to pay.</span>
          </span>
          <AutoRefresh />
        </Notice>
      )}

      {state === "payable" && (
        <>
          {link.expiresAt && <p className="tr-muted">Payable until {formatDateTime(link.expiresAt)}.</p>}
          <section className={styles.method} aria-labelledby="pay-pix">
            <h2 id="pay-pix" className={styles.methodTitle}>
              <Icon icon={QrIcon} />
              Pay with Pix
            </h2>
            {link.pix ? (
              <div className={styles.pix}>
                <QrCode value={link.pix.copyPaste} label={`Pix QR code for ${amount} to ${link.merchantName}`} />
                <div className="tr-stack">
                  <p className={styles.hint}>
                    Scan with any Pix app, or copy the code and paste it in the Vintém wallet.
                  </p>
                  <div className="tr-field">
                    <label htmlFor="pix-code" className="tr-field__label">
                      Pix copy and paste
                    </label>
                    <textarea
                      id="pix-code"
                      readOnly
                      rows={4}
                      value={link.pix.copyPaste}
                      className={`tr-input tr-mono ${styles.code}`}
                    />
                  </div>
                  <div>
                    <CopyButton value={link.pix.copyPaste} label="Copy Pix code" />
                  </div>
                  <p className="tr-muted" role="status">
                    Waiting for the payment. Code valid until {formatDateTime(link.pix.expiresAt)}.
                  </p>
                </div>
                <AutoRefresh />
              </div>
            ) : (
              <ShowPixForm linkId={link.id} />
            )}
          </section>

          <section className={styles.method} aria-labelledby="pay-card">
            <h2 id="pay-card" className={styles.methodTitle}>
              <Icon icon={CreditCard} />
              Pay by card
            </h2>
            <p className={styles.hint}>
              Sandbox: <span className="tr-mono">4111 1111 1111 1111</span> is approved, numbers ending in{" "}
              <span className="tr-mono">0051</span> are declined. Any future expiry and code.
            </p>
            <CardForm linkId={link.id} idempotencyKey={randomUUID()} amount={amount} />
          </section>
        </>
      )}
    </>
  );
}
