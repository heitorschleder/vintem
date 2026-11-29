import { randomUUID } from "node:crypto";
import type { Metadata } from "next";
import { CopyButton } from "@/components/CopyButton";
import { PageHeader } from "@/components/PageHeader";
import { StatusBadge } from "@/components/StatusBadge";
import table from "@/components/table.module.css";
import { formatDateTime } from "@/lib/dates";
import { formatMinor } from "@/lib/money";
import { availableActions, methodLabel, refundableMinor, statusLabel, statusTone } from "@/lib/payments";
import { loadPayment } from "./load";
import { PaymentActions } from "./PaymentActions";

export const metadata: Metadata = { title: "Payment" };

export default async function PaymentPage({ params }: { params: Promise<{ id: string }> }) {
  const { id } = await params;
  const payment = await loadPayment(id);
  const money = (minor: number) => formatMinor(minor, payment.currency);
  const actions = availableActions(payment);

  return (
    <>
      <PageHeader
        title={payment.description || "Untitled payment"}
        back={{ href: "/payments", label: "Payments" }}
        description={`${methodLabel(payment)} · ${money(payment.amountMinor)}`}
        badge={<StatusBadge label={statusLabel(payment.status)} tone={statusTone(payment.status)} />}
      />

      <section className="panel" aria-labelledby="summary">
        <h2 id="summary" className="visually-hidden">
          Summary
        </h2>
        <dl className="details">
          <dt>Payment ID</dt>
          <dd className="mono">{payment.id}</dd>
          <dt>Method</dt>
          <dd>{methodLabel(payment)}</dd>
          <dt>Amount</dt>
          <dd className="num">
            {money(payment.amountMinor)}
          </dd>
          {payment.method === "CARD" && (
            <>
              <dt>Captured</dt>
              <dd className="num">
                {money(payment.capturedMinor)}
              </dd>
            </>
          )}
          <dt>Refunded</dt>
          <dd className="num">
            {money(payment.refundedMinor)}
          </dd>
          {payment.declineReason && (
            <>
              <dt>Decline reason</dt>
              <dd className="mono">{payment.declineReason}</dd>
            </>
          )}
          <dt>Created</dt>
          <dd>{formatDateTime(payment.createdAt)}</dd>
          <dt>Last update</dt>
          <dd>{formatDateTime(payment.updatedAt)}</dd>
        </dl>
      </section>

      {actions.length > 0 && (
        <section className="section" aria-labelledby="actions">
          <h2 id="actions">Actions</h2>
          <PaymentActions
            paymentId={payment.id}
            currency={payment.currency}
            actions={actions}
            authorizedMinor={payment.amountMinor}
            refundableMinor={refundableMinor(payment)}
            keys={{ capture: randomUUID(), void: randomUUID(), refund: randomUUID() }}
          />
        </section>
      )}

      {payment.pix && (
        <section className="section" aria-labelledby="pix">
          <h2 id="pix">Pix charge</h2>
          <div className="panel stack">
            <dl className="details">
              <dt>Transaction ID</dt>
              <dd className="mono">{payment.pix.txid}</dd>
              <dt>Expires</dt>
              <dd>{formatDateTime(payment.pix.expiresAt)}</dd>
              <dt>Copy-paste code</dt>
              <dd className="mono">{payment.pix.copyPaste}</dd>
            </dl>
            <div>
              <CopyButton value={payment.pix.copyPaste} label="Copy Pix code" />
            </div>
          </div>
        </section>
      )}

      {payment.risk && (
        <section className="section" aria-labelledby="risk">
          <h2 id="risk">Risk score: {payment.risk.score}</h2>
          {payment.risk.signals.length === 0 ? (
            <p className="muted">No antifraud rule fired for this payment.</p>
          ) : (
            <div className={table.wrap}>
              <table className={table.table}>
                <thead>
                  <tr>
                    <th scope="col">Rule</th>
                    <th scope="col">Reason</th>
                    <th scope="col" className={table.num}>
                      Points
                    </th>
                  </tr>
                </thead>
                <tbody>
                  {payment.risk.signals.map((signal) => (
                    <tr key={signal.rule}>
                      <td className="mono">{signal.rule}</td>
                      <td>{signal.reason}</td>
                      <td className={`num ${table.num}`}>{signal.score}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </section>
      )}
    </>
  );
}
