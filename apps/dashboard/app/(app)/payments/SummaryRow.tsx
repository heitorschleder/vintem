import { Notice, StatCard } from "@heitorschleder/trama";
import { Banknote, ShieldCheck, Undo2 } from "lucide-react";
import { api } from "@/lib/api";
import { TIME_ZONE } from "@/lib/dates";
import { orNull, startOfToday, summaryFigures } from "@/lib/summary";
import type { PaymentSummary } from "@/lib/types";
import styles from "./payments.module.css";

/** Today's figures from GET /payments/summary. "Today" is the merchant's day in DASHBOARD_TIME_ZONE. */
export async function SummaryRow() {
  const from = startOfToday(new Date(), TIME_ZONE);
  const summary = await orNull(() => api<PaymentSummary>(`/payments/summary?from=${encodeURIComponent(from.toISOString())}`));
  return (
    <section aria-labelledby="today" className={styles.today}>
      <h2 id="today" className="tr-visually-hidden">
        Today
      </h2>
      {summary ? <Figures summary={summary} /> : <Notice tone="error">Today&apos;s figures could not be loaded. The list below is up to date.</Notice>}
    </section>
  );
}

function Figures({ summary }: { summary: PaymentSummary }) {
  const figures = summaryFigures(summary);
  const withNote = (value: string, note: string) => (
    <>
      {value}
      <span className={styles.note}>{note}</span>
    </>
  );
  const payments = summary.paymentCount === 1 ? "1 payment created" : `${summary.paymentCount} payments created`;
  return (
    <div className="tr-stat-row">
      <StatCard label="Captured today" icon={Banknote} value={withNote(figures.volume, payments)} />
      <StatCard label="Card approval today" icon={ShieldCheck} value={withNote(figures.approval.value, figures.approval.note)} />
      <StatCard label="Refunded today" icon={Undo2} value={withNote(figures.refunds.value, figures.refunds.note)} />
    </div>
  );
}

export function SummaryRowLoading() {
  return (
    <section aria-label="Today" aria-busy="true" className={styles.today}>
      <p className="tr-muted">Loading today&apos;s figures…</p>
    </section>
  );
}
