import { EmptyState, Icon, Notice, PageHeader, Pager, StatusBadge } from "@heitorschleder/trama";
import { ChevronRight, History, Receipt, SearchX } from "lucide-react";
import type { Metadata } from "next";
import Link from "next/link";
import { Suspense } from "react";
import { MethodLabel } from "@/components/MethodLabel";
import { api } from "@/lib/api";
import { apiQuery, filterSearch, hasFilters, parseFilters } from "@/lib/filters";
import { formatDateTime, TIME_ZONE } from "@/lib/dates";
import { ApiError } from "@/lib/payments-client";
import { statusIcon, statusLabel, statusTone } from "@/lib/payments";
import { problemMessage } from "@/lib/problems";
import type { PaymentPage } from "@/lib/types";
import { formatMinor } from "@heitorschleder/trama";
import { Filters } from "./Filters";
import { SummaryRow, SummaryRowLoading } from "./SummaryRow";
import styles from "./payments.module.css";

export const metadata: Metadata = { title: "Payments" };

const PAGE_SIZE = 25;

type Params = { startingAfter?: string; from?: string; to?: string; method?: string; status?: string };

export default async function PaymentsPage({ searchParams }: { searchParams: Promise<Params> }) {
  const { startingAfter, ...rawFilters } = await searchParams;
  const { filters, problem } = parseFilters(rawFilters);
  const filtered = hasFilters(filters);
  const search = filterSearch(filters);
  const newest = search ? `/payments?${search}` : "/payments";
  const query = apiQuery(filters, TIME_ZONE);
  query.set("limit", String(PAGE_SIZE));
  if (startingAfter) query.set("startingAfter", startingAfter);

  let page: PaymentPage;
  try {
    page = await api<PaymentPage>(`/payments?${query}`);
  } catch (error) {
    if (!(error instanceof ApiError) || error.type === "unavailable") throw error;
    return (
      <>
        <PageHeader title="Payments" />
        <div className="tr-stack">
          <Notice tone="error">{problemMessage(error)}</Notice>
          <Link href={newest}>Go to the newest payments</Link>
        </div>
      </>
    );
  }

  const last = page.data.at(-1);
  return (
    <>
      <PageHeader title="Payments" description="Card and Pix payments made with your API keys, newest first." />
      {!startingAfter && !filtered && (
        <Suspense fallback={<SummaryRowLoading />}>
          <SummaryRow />
        </Suspense>
      )}
      <Filters filters={filters} />
      {problem && (
        <div className="gap-bottom">
          <Notice tone="info">{problem}</Notice>
        </div>
      )}
      {page.data.length === 0 ? (
        startingAfter ? (
          <EmptyState title="No older payments" icon={History}>
            <Link href={newest}>Back to the newest payments</Link>
          </EmptyState>
        ) : filtered ? (
          <EmptyState title="No payments match these filters" icon={SearchX}>
            Widen the dates or pick another method or status. <Link href="/payments">Clear the filters</Link>
          </EmptyState>
        ) : (
          <EmptyState title="No payments yet" icon={Receipt}>
            Payments appear here once your integration creates them through the API. The README&apos;s payments
            walkthrough shows how to create a Pix charge or a card payment.
          </EmptyState>
        )
      ) : (
        <>
          <div className="tr-table-wrap">
            <table className={`tr-table ${styles.table}`}>
              <thead>
                <tr>
                  <th scope="col">Created</th>
                  <th scope="col">Description</th>
                  <th scope="col">Method</th>
                  <th scope="col">Status</th>
                  <th scope="col" className="tr-num">
                    Amount
                  </th>
                  <th scope="col" className="tr-num">
                    Refunded
                  </th>
                  <th aria-hidden="true" />
                </tr>
              </thead>
              <tbody>
                {page.data.map((payment) => {
                  const description = payment.description || "Untitled payment";
                  return (
                    <tr key={payment.id}>
                      <td className={`nowrap ${styles.colCreated}`}>{formatDateTime(payment.createdAt)}</td>
                      <td className={`tr-truncate ${styles.colDescription}`}>
                        <Link href={`/payments/${payment.id}`} className={styles.description}>
                          {description}
                        </Link>
                      </td>
                      <td className={styles.colMethod}>
                        <MethodLabel payment={payment} />
                      </td>
                      <td className={styles.colStatus}>
                        <StatusBadge
                          label={statusLabel(payment.status)}
                          tone={statusTone(payment.status)}
                          icon={statusIcon(payment.status)}
                        />
                      </td>
                      <td className={`tr-num ${styles.colAmount}`}>{formatMinor(payment.amountMinor, payment.currency)}</td>
                      <td className={`tr-num ${styles.colRefunded}`}>
                        {payment.refundedMinor > 0 ? formatMinor(payment.refundedMinor, payment.currency) : "—"}
                      </td>
                      <td className={styles.colOpen}>
                        <Link href={`/payments/${payment.id}`} className={styles.open} tabIndex={-1} aria-hidden="true">
                          <Icon icon={ChevronRight} />
                        </Link>
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
          <Pager
            linkAs={Link}
            previous={startingAfter ? { href: newest, label: "Newest payments" } : undefined}
            next={
              page.hasMore && last
                ? { href: `/payments?${search ? `${search}&` : ""}startingAfter=${encodeURIComponent(last.id)}`, label: "Older payments" }
                : undefined
            }
          />
        </>
      )}
    </>
  );
}
