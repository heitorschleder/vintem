"use client";

import { BarChart, Donut, LineChart, formatMinor } from "@heitorschleder/trama";
import { countTick, dayLabel, declineReasonLabel } from "@/lib/report";
import type { PaymentReport } from "@/lib/types";
import styles from "./reports.module.css";

const METHOD_LABELS = { PIX: "Pix", CARD: "Card" } as const;
const WHOLE = new Intl.NumberFormat("pt-BR");

/** The charts take formatting functions, so they are built here, on the client, from the report JSON. */
export function ReportCharts({ report }: { report: PaymentReport }) {
  const money = (minor: number) => formatMinor(minor, report.currency);
  // Axis ticks in whole units: R$ 3.000 reads faster than R$ 3.000,00 at axis size.
  const moneyTick = (minor: number) => `${money(0).split(" ")[0]} ${WHOLE.format(Math.round(minor / 100))}`;
  const count = (value: number) => WHOLE.format(value);
  const labels = report.days.map((day) => dayLabel(day.date));

  return (
    <div className={styles.charts}>
      <section className={`tr-panel ${styles.wide}`}>
        <LineChart
          title="Received per day"
          description="Card captures and Pix payments, and refunds sent back, on the day the money moved"
          labels={labels}
          xLabel="Day"
          series={[
            { name: "Received", values: report.days.map((day) => day.volumeMinor) },
            { name: "Refunded", values: report.days.map((day) => day.refundedMinor) },
          ]}
          formatValue={money}
          tickFormat={moneyTick}
        />
      </section>
      <section className="tr-panel">
        <Donut
          title="Method mix"
          description="Share of the money received"
          xLabel="Method"
          data={report.methods.map((m) => ({ label: METHOD_LABELS[m.method], value: m.volumeMinor }))}
          formatValue={money}
          empty="No money was received in this range."
        />
      </section>
      <section className="tr-panel">
        <BarChart
          title="Card decline reasons"
          description="Card payments created in this range that the processor or the risk rules declined"
          layout="horizontal"
          xLabel="Reason"
          data={report.cards.declineReasons.map((r) => ({ label: declineReasonLabel(r.reason), value: r.count }))}
          formatValue={count}
          tickFormat={countTick}
          empty="No card payment was declined in this range."
        />
      </section>
      <section className={`tr-panel ${styles.wide}`}>
        <BarChart
          title="Payments per day"
          description="Card payments and Pix charges created, whatever happened to them next"
          xLabel="Day"
          data={report.days.map((day, i) => ({ label: labels[i] ?? day.date, value: day.paymentCount }))}
          formatValue={count}
          tickFormat={countTick}
        />
      </section>
    </div>
  );
}
