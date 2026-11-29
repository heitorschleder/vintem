import type { Metadata } from "next";
import Link from "next/link";
import { EmptyState } from "@/components/EmptyState";
import { Notice } from "@/components/Notice";
import { PageHeader } from "@/components/PageHeader";
import { StatusBadge } from "@/components/StatusBadge";
import table from "@/components/table.module.css";
import { api } from "@/lib/api";
import { formatDateTime } from "@/lib/dates";
import { formatMinor } from "@/lib/money";
import { ApiError } from "@/lib/payments-client";
import { methodLabel, statusLabel, statusTone } from "@/lib/payments";
import { problemMessage } from "@/lib/problems";
import type { PaymentPage } from "@/lib/types";
import styles from "./payments.module.css";

export const metadata: Metadata = { title: "Payments" };

const PAGE_SIZE = 25;

export default async function PaymentsPage({ searchParams }: { searchParams: Promise<{ startingAfter?: string }> }) {
  const { startingAfter } = await searchParams;
  const query = new URLSearchParams({ limit: String(PAGE_SIZE) });
  if (startingAfter) query.set("startingAfter", startingAfter);

  let page: PaymentPage;
  try {
    page = await api<PaymentPage>(`/payments?${query}`);
  } catch (error) {
    if (!(error instanceof ApiError) || error.type === "unavailable") throw error;
    return (
      <>
        <PageHeader title="Payments" />
        <div className="stack">
          <Notice tone="error">{problemMessage(error)}</Notice>
          <Link href="/payments">Go to the newest payments</Link>
        </div>
      </>
    );
  }

  const last = page.data.at(-1);
  return (
    <>
      <PageHeader title="Payments" description="Card and Pix payments made with your API keys, newest first." />
      {page.data.length === 0 ? (
        startingAfter ? (
          <EmptyState title="No older payments">
            <Link href="/payments">Back to the newest payments</Link>
          </EmptyState>
        ) : (
          <EmptyState title="No payments yet">
            Payments appear here once your integration creates them through the API. The README&apos;s payments
            walkthrough shows how to create a Pix charge or a card payment.
          </EmptyState>
        )
      ) : (
        <>
          <div className={table.wrap}>
            <table className={`${table.table} ${styles.table}`}>
              <thead>
                <tr>
                  <th scope="col">Created</th>
                  <th scope="col">Description</th>
                  <th scope="col">Method</th>
                  <th scope="col">Status</th>
                  <th scope="col" className={table.num}>
                    Amount
                  </th>
                  <th scope="col" className={table.num}>
                    Refunded
                  </th>
                </tr>
              </thead>
              <tbody>
                {page.data.map((payment) => (
                  <tr key={payment.id}>
                    <td className={`${table.nowrap} ${styles.colCreated}`}>{formatDateTime(payment.createdAt)}</td>
                    <td className={`${table.truncate} ${styles.colDescription}`}>
                      <Link href={`/payments/${payment.id}`} className={styles.description}>
                        {payment.description || "Untitled payment"}
                      </Link>
                    </td>
                    <td className={`${table.nowrap} ${styles.colMethod}`}>{methodLabel(payment)}</td>
                    <td className={styles.colStatus}>
                      <StatusBadge label={statusLabel(payment.status)} tone={statusTone(payment.status)} />
                    </td>
                    <td className={`num ${table.num} ${styles.colAmount}`}>
                      {formatMinor(payment.amountMinor, payment.currency)}
                    </td>
                    <td className={`num ${table.num} ${styles.colRefunded}`}>
                      {payment.refundedMinor > 0 ? formatMinor(payment.refundedMinor, payment.currency) : "—"}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
          <nav className={table.pager} aria-label="Pages">
            <span>{startingAfter && <Link href="/payments">← Newest payments</Link>}</span>
            <span>
              {page.hasMore && last && (
                <Link href={`/payments?startingAfter=${encodeURIComponent(last.id)}`}>Older payments →</Link>
              )}
            </span>
          </nav>
        </>
      )}
    </>
  );
}
