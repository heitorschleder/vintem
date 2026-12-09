import { CopyButton, EmptyState, Icon, PageHeader, StatusBadge, formatMinor } from "@heitorschleder/trama";
import { ExternalLink, Link2 } from "lucide-react";
import type { Metadata } from "next";
import Link from "next/link";
import { ViewerNotice } from "@/components/ViewerNotice";
import { api, getMerchant } from "@/lib/api";
import { formatDateTime } from "@/lib/dates";
import { linkStatus } from "@/lib/links";
import { canChange } from "@/lib/roles";
import type { PaymentLinkPage } from "@/lib/types";
import { CreateLinkForm } from "./CreateLinkForm";
import styles from "./payment-links.module.css";

export const metadata: Metadata = { title: "Payment links" };

const LIMIT = 50;

export default async function PaymentLinksPage() {
  const [links, merchant] = await Promise.all([api<PaymentLinkPage>(`/payment-links?limit=${LIMIT}`), getMerchant()]);
  return (
    <>
      <PageHeader
        title="Payment links"
        description="A link asks a buyer for one payment. They open it, pay by Pix or card, and it shows as paid here."
      />

      <div className="tr-stack">
        {canChange(merchant) ? (
          <div className="tr-panel">
            <CreateLinkForm />
          </div>
        ) : (
          <ViewerNotice>Only owners can create payment links.</ViewerNotice>
        )}

        {links.data.length === 0 ? (
          <EmptyState title="No payment links yet" icon={Link2}>
            Create one above and send its URL to the buyer, by chat or e-mail. Each link is paid once.
          </EmptyState>
        ) : (
          <div className="tr-table-wrap">
            <table className="tr-table">
              <thead>
                <tr>
                  <th scope="col">Description</th>
                  <th scope="col" className="tr-num">
                    Amount
                  </th>
                  <th scope="col">Status</th>
                  <th scope="col" className={styles.hideNarrow}>
                    Expires
                  </th>
                  <th scope="col" className={styles.hideNarrow}>
                    Created
                  </th>
                  <th scope="col">
                    <span className="tr-visually-hidden">Actions</span>
                  </th>
                </tr>
              </thead>
              <tbody>
                {links.data.map((link) => {
                  const status = linkStatus(link.status);
                  return (
                    <tr key={link.id}>
                      <td className={styles.what}>{link.description}</td>
                      <td className="tr-num nowrap">{formatMinor(link.amountMinor, link.currency)}</td>
                      <td>
                        <StatusBadge label={status.label} tone={status.tone} icon={status.icon} />
                      </td>
                      <td className={`nowrap ${styles.hideNarrow}`}>
                        {link.expiresAt ? formatDateTime(link.expiresAt) : "Never"}
                      </td>
                      <td className={`nowrap ${styles.hideNarrow}`}>{formatDateTime(link.createdAt)}</td>
                      <td>
                        <div className={styles.actions}>
                          {link.status === "PAID" && link.paymentId ? (
                            <Link href={`/payments/${link.paymentId}`}>View payment</Link>
                          ) : (
                            link.status === "OPEN" && <CopyButton value={link.url} label="Copy link" />
                          )}
                          <a href={link.url} target="_blank" rel="noreferrer" className={`tr-row ${styles.hideNarrow}`}>
                            <Icon icon={ExternalLink} />
                            Open
                            <span className="tr-visually-hidden"> the payment page of {link.description}</span>
                          </a>
                        </div>
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
        )}
        {links.hasMore && <p className="tr-muted">Showing the latest {LIMIT} links.</p>}
      </div>
    </>
  );
}
