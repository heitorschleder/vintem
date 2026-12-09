import { CopyButton, formatMinor, Notice, PageHeader, StatusBadge } from "@heitorschleder/trama";
import { randomUUID } from "node:crypto";
import type { Metadata } from "next";
import Link from "next/link";
import { MethodLabel } from "@/components/MethodLabel";
import { ViewerNotice } from "@/components/ViewerNotice";
import { getMerchant } from "@/lib/api";
import { formatDateTime } from "@/lib/dates";
import { availableActions, refundableMinor, statusIcon, statusLabel, statusTone } from "@/lib/payments";
import { canChange } from "@/lib/roles";
import { paymentTimeline } from "@/lib/timeline";
import { loadOperations, loadPayment } from "./load";
import { PaymentActions } from "./PaymentActions";
import { Timeline } from "./Timeline";
import styles from "./payment.module.css";

export const metadata: Metadata = { title: "Payment" };

export default async function PaymentPage({ params }: { params: Promise<{ id: string }> }) {
  const { id } = await params;
  const payment = await loadPayment(id);
  const [operations, merchant] = await Promise.all([loadOperations(payment.id), getMerchant()]);
  const money = (minor: number) => formatMinor(minor, payment.currency);
  const actions = availableActions(payment);

  return (
    <>
      <PageHeader
        title={payment.description || "Untitled payment"}
        back={{ href: "/payments", label: "Payments" }}
        linkAs={Link}
        description={
          <span className={styles.subtitle}>
            <MethodLabel payment={payment} />
            <span aria-hidden="true">·</span>
            <span className="tr-num">{money(payment.amountMinor)}</span>
          </span>
        }
        badge={<StatusBadge label={statusLabel(payment.status)} tone={statusTone(payment.status)} icon={statusIcon(payment.status)} />}
      />

      <div className={styles.layout}>
        <div className={styles.main}>
          <section className="tr-panel" aria-labelledby="summary">
            <h2 id="summary" className={styles.panelTitle}>
              Summary
            </h2>
            <dl className={`tr-details ${styles.figures}`}>
              <dt>Amount</dt>
              <dd className="tr-num">{money(payment.amountMinor)}</dd>
              {payment.method === "CARD" && (
                <>
                  <dt>Captured</dt>
                  <dd className="tr-num">{money(payment.capturedMinor)}</dd>
                </>
              )}
              <dt>Refunded</dt>
              <dd className="tr-num">{money(payment.refundedMinor)}</dd>
              {actions.includes("refund") && (
                <>
                  <dt>Left to refund</dt>
                  <dd className="tr-num">{money(refundableMinor(payment))}</dd>
                </>
              )}
              {payment.declineReason && (
                <>
                  <dt>Decline reason</dt>
                  <dd className="tr-mono">{payment.declineReason}</dd>
                </>
              )}
              <dt>Payment ID</dt>
              <dd className="tr-mono">{payment.id}</dd>
              <dt>Created</dt>
              <dd>{formatDateTime(payment.createdAt)}</dd>
              <dt>Last update</dt>
              <dd>{formatDateTime(payment.updatedAt)}</dd>
            </dl>
          </section>

          {actions.length > 0 && (
            <section className="tr-section" aria-labelledby="actions">
              <h2 id="actions">Actions</h2>
              {canChange(merchant) ? (
                <PaymentActions
                  paymentId={payment.id}
                  currency={payment.currency}
                  actions={actions}
                  authorizedMinor={payment.amountMinor}
                  refundableMinor={refundableMinor(payment)}
                  keys={{ capture: randomUUID(), void: randomUUID(), refund: randomUUID() }}
                />
              ) : (
                <ViewerNotice>Only owners can capture, void or refund payments.</ViewerNotice>
              )}
            </section>
          )}

          {payment.pix && (
            <section className="tr-section" aria-labelledby="pix">
              <h2 id="pix">Pix charge</h2>
              <div className="tr-panel tr-stack">
                <dl className="tr-details">
                  <dt>Transaction ID</dt>
                  <dd className="tr-mono">{payment.pix.txid}</dd>
                  <dt>Expires</dt>
                  <dd>{formatDateTime(payment.pix.expiresAt)}</dd>
                  <dt>Copy-paste code</dt>
                  <dd className="tr-mono">{payment.pix.copyPaste}</dd>
                </dl>
                <div>
                  <CopyButton value={payment.pix.copyPaste} label="Copy Pix code" />
                </div>
              </div>
            </section>
          )}

          {payment.risk && (
            <section className="tr-section" aria-labelledby="risk">
              <h2 id="risk">Risk score: {payment.risk.score}</h2>
              {payment.risk.signals.length === 0 ? (
                <p className="tr-muted">No antifraud rule fired for this payment.</p>
              ) : (
                <div className="tr-table-wrap">
                  <table className="tr-table">
                    <thead>
                      <tr>
                        <th scope="col">Rule</th>
                        <th scope="col">Reason</th>
                        <th scope="col" className="tr-num">
                          Points
                        </th>
                      </tr>
                    </thead>
                    <tbody>
                      {payment.risk.signals.map((signal) => (
                        <tr key={signal.rule}>
                          <td className="tr-mono">{signal.rule}</td>
                          <td>{signal.reason}</td>
                          <td className="tr-num">{signal.score}</td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              )}
            </section>
          )}
        </div>

        <section className={`tr-panel ${styles.history}`} aria-labelledby="history">
          <h2 id="history" className={styles.panelTitle}>
            History
          </h2>
          {operations ? (
            <Timeline steps={paymentTimeline(payment, operations)} />
          ) : (
            <Notice tone="error">The payment&apos;s history could not be loaded. The figures on this page are up to date.</Notice>
          )}
        </section>
      </div>
    </>
  );
}
