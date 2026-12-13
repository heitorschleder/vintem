import { EmptyState, formatMinor, Notice, PageHeader, StatCard } from "@heitorschleder/trama";
import { Banknote, ChartLine, ReceiptText, ShieldCheck, Undo2 } from "lucide-react";
import type { Metadata } from "next";
import { api, getMerchant } from "@/lib/api";
import { TIME_ZONE } from "@/lib/dates";
import { ApiError } from "@/lib/payments-client";
import { problemMessage } from "@/lib/problems";
import { parseRange, rangeInstants, todayIn } from "@/lib/range";
import { dayLabel, reportFigures, sampleOverlap } from "@/lib/report";
import type { PaymentReport } from "@/lib/types";
import { RangePicker } from "./RangePicker";
import { ReportCharts } from "./ReportCharts";
import styles from "./reports.module.css";

export const metadata: Metadata = { title: "Reports" };

/** "Brasilia Time" for America/Sao_Paulo: the zone the report's days follow (DASHBOARD_TIME_ZONE). */
const ZONE_NAME =
  new Intl.DateTimeFormat("en-GB", { timeZone: TIME_ZONE, timeZoneName: "longGeneric" })
    .formatToParts(new Date())
    .find((part) => part.type === "timeZoneName")?.value ?? TIME_ZONE;

export default async function ReportsPage({ searchParams }: { searchParams: Promise<{ from?: string; to?: string }> }) {
  const params = await searchParams;
  const today = todayIn(new Date(), TIME_ZONE);
  const { range, problem } = parseRange(params, today);
  const { from, to } = rangeInstants(range, TIME_ZONE);
  const sample = (await getMerchant()).sampleData;
  const query = new URLSearchParams({ from: from.toISOString(), to: to.toISOString(), timeZone: TIME_ZONE });

  const header = (
    <>
      <PageHeader title="Reports" description={`Money received, card approvals and refunds per day. Days follow ${ZONE_NAME}.`} />
      <RangePicker range={range} today={today} />
      {problem && (
        <div className="gap-bottom">
          <Notice tone="info">{problem} Showing the last 30 days instead.</Notice>
        </div>
      )}
      {sample && sampleOverlap(range, sample) && (
        <div className="gap-bottom">
          <Notice tone="info">
            Includes sample data generated for the demo: {dayLabel(sample.firstDay)} – {dayLabel(sample.lastDay)}.
          </Notice>
        </div>
      )}
    </>
  );

  let report: PaymentReport;
  try {
    report = await api<PaymentReport>(`/payments/report?${query}`);
  } catch (error) {
    if (!(error instanceof ApiError) || error.type === "unavailable") throw error;
    return (
      <>
        {header}
        <Notice tone="error">{problemMessage(error)}</Notice>
      </>
    );
  }

  const figures = reportFigures(report);
  const period = `${dayLabel(range.from)} – ${dayLabel(range.to)}`;
  const money = (minor: number) => formatMinor(minor, report.currency);
  const withNote = (value: string, note: string) => (
    <>
      {value}
      <span className={styles.note}>{note}</span>
    </>
  );

  return (
    <>
      {header}
      <h2 className="tr-visually-hidden">{period}</h2>
      {figures.empty ? (
        <EmptyState title={`No payments between ${dayLabel(range.from)} and ${dayLabel(range.to)}`} icon={ChartLine}>
          Pick another range, or create payments through the API. The report counts card payments and Pix charges created
          in the range, and money captured, paid or refunded in it.
        </EmptyState>
      ) : (
        <>
          <section aria-label="Totals for the range" className={`tr-stat-row ${styles.figures}`}>
            <StatCard label="Received" icon={Banknote} value={withNote(money(figures.received), "Card captures and Pix payments")} />
            <StatCard
              label="Payments"
              icon={ReceiptText}
              value={withNote(String(figures.payments), "Card payments and Pix charges created")}
            />
            <StatCard
              label="Card approval"
              icon={ShieldCheck}
              value={
                figures.approval === null
                  ? withNote("—", "No card payments in this range")
                  : withNote(`${figures.approval}%`, `${report.cards.approved} of ${figures.cardsSeen} card payments`)
              }
            />
            <StatCard
              label="Refunded"
              icon={Undo2}
              value={withNote(
                money(figures.refunded),
                figures.refunds === 0 ? "No refunds" : `${figures.refunds} ${figures.refunds === 1 ? "refund" : "refunds"}`,
              )}
            />
          </section>
          <ReportCharts report={report} />
        </>
      )}
    </>
  );
}
