import type { Metadata } from "next";
import Link from "next/link";
import { EmptyState } from "@/components/EmptyState";
import { PageHeader } from "@/components/PageHeader";
import { StatusBadge } from "@/components/StatusBadge";
import controls from "@/components/controls.module.css";
import table from "@/components/table.module.css";
import { api } from "@/lib/api";
import { formatDateTime } from "@/lib/dates";
import { isUuid } from "@/lib/ids";
import type { DataList, Delivery, DeliveryStatus, WebhookEndpoint } from "@/lib/types";
import { deliveryStatus, lastResponse } from "@/lib/webhooks";
import { AddEndpointForm } from "./AddEndpointForm";
import { DeleteEndpointButton } from "./DeleteEndpointButton";
import styles from "./webhooks.module.css";

export const metadata: Metadata = { title: "Webhooks" };

const MAX_ENDPOINTS = 5;
const DELIVERY_LIMIT = 50;
const STATUSES: ReadonlyArray<{ value: DeliveryStatus; label: string }> = [
  { value: "PENDING", label: "Pending or retrying" },
  { value: "SUCCEEDED", label: "Succeeded" },
  { value: "FAILED", label: "Failed" },
];

export default async function WebhooksPage({
  searchParams,
}: {
  searchParams: Promise<{ status?: string; endpoint?: string }>;
}) {
  const params = await searchParams;
  const status = STATUSES.find((s) => s.value === params.status)?.value;
  const endpointId = params.endpoint && isUuid(params.endpoint) ? params.endpoint : undefined;

  const query = new URLSearchParams({ limit: String(DELIVERY_LIMIT) });
  if (status) query.set("status", status);
  if (endpointId) query.set("endpointId", endpointId);

  const [endpoints, deliveries] = await Promise.all([
    api<DataList<WebhookEndpoint>>("/webhook-endpoints"),
    api<DataList<Delivery>>(`/webhook-deliveries?${query}`),
  ]);
  const urlOf = new Map(endpoints.data.map((e) => [e.id, e.url]));
  const filtered = Boolean(status || endpointId);

  return (
    <>
      <PageHeader
        title="Webhooks"
        description="Vintém sends every payment event to each endpoint, signed, and retries failures with backoff for 8 attempts."
      />

      <section aria-labelledby="endpoints">
        <h2 id="endpoints" className="gap-heading">
          Endpoints <span className="muted">({endpoints.data.length} of {MAX_ENDPOINTS})</span>
        </h2>
        <div className="stack">
          {endpoints.data.length > 0 && (
            <div className={table.wrap}>
              <table className={table.table}>
                <thead>
                  <tr>
                    <th scope="col">URL</th>
                    <th scope="col" className={styles.hideNarrow}>
                      Added
                    </th>
                    <th scope="col">
                      <span className="visually-hidden">Actions</span>
                    </th>
                  </tr>
                </thead>
                <tbody>
                  {endpoints.data.map((endpoint) => (
                    <tr key={endpoint.id}>
                      <td className={`mono ${styles.url}`} title={endpoint.url}>
                        {endpoint.url}
                      </td>
                      <td className={`${table.nowrap} ${styles.hideNarrow}`}>{formatDateTime(endpoint.createdAt)}</td>
                      <td>
                        <DeleteEndpointButton endpointId={endpoint.id} url={endpoint.url} />
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
          <div className="panel">
            {endpoints.data.length >= MAX_ENDPOINTS ? (
              <p className="muted">You have {MAX_ENDPOINTS} endpoints, the most allowed. Delete one to add another.</p>
            ) : (
              <AddEndpointForm />
            )}
          </div>
        </div>
      </section>

      <section className="section" aria-labelledby="deliveries">
        <h2 id="deliveries">Delivery log</h2>
        <form method="get" className={styles.filters} aria-label="Filter deliveries">
          <div className={controls.field}>
            <label htmlFor="filter-status" className={controls.label}>
              Status
            </label>
            <select id="filter-status" name="status" defaultValue={status ?? ""} className={styles.select}>
              <option value="">All</option>
              {STATUSES.map((s) => (
                <option key={s.value} value={s.value}>
                  {s.label}
                </option>
              ))}
            </select>
          </div>
          <div className={controls.field}>
            <label htmlFor="filter-endpoint" className={controls.label}>
              Endpoint
            </label>
            <select id="filter-endpoint" name="endpoint" defaultValue={endpointId ?? ""} className={styles.select}>
              <option value="">All endpoints</option>
              {endpoints.data.map((e) => (
                <option key={e.id} value={e.id}>
                  {e.url}
                </option>
              ))}
            </select>
          </div>
          <button type="submit" className={`${controls.button} ${controls.secondary}`}>
            Apply
          </button>
          {filtered && <Link href="/webhooks">Clear filters</Link>}
        </form>

        {deliveries.data.length === 0 ? (
          filtered ? (
            <EmptyState title="No deliveries match these filters">
              <Link href="/webhooks">Show all deliveries</Link>
            </EmptyState>
          ) : (
            <EmptyState title="No deliveries yet">
              {endpoints.data.length === 0
                ? "Add an endpoint above. Each new payment event is then delivered to it and logged here."
                : "Events are logged here as soon as a payment is created, captured, refunded or settled."}
            </EmptyState>
          )
        ) : (
          <>
            <div className={table.wrap}>
              <table className={table.table}>
                <thead>
                  <tr>
                    <th scope="col">Event</th>
                    <th scope="col">Status</th>
                    <th scope="col" className={styles.hideNarrow}>
                      Endpoint
                    </th>
                    <th scope="col" className={`${table.num} ${styles.hideNarrow}`}>
                      Attempts
                    </th>
                    <th scope="col" className={styles.hideNarrow}>
                      Last response
                    </th>
                    <th scope="col" className={styles.hideNarrow}>
                      Created
                    </th>
                  </tr>
                </thead>
                <tbody>
                  {deliveries.data.map((delivery) => {
                    const shown = deliveryStatus(delivery);
                    const response = lastResponse({
                      responseStatus: delivery.lastResponseStatus,
                      error: delivery.lastError,
                    });
                    return (
                      <tr key={delivery.id}>
                        <td className="mono">
                          <Link href={`/webhooks/deliveries/${delivery.id}`}>{delivery.eventType}</Link>
                        </td>
                        <td>
                          <StatusBadge label={shown.label} tone={shown.tone} />
                        </td>
                        <td className={`mono ${styles.url} ${styles.hideNarrow}`}>
                          {urlOf.get(delivery.endpointId) ?? "Deleted endpoint"}
                        </td>
                        <td className={`num ${table.num} ${styles.hideNarrow}`}>{delivery.attemptCount}</td>
                        <td
                          className={`${styles.hideNarrow} ${delivery.lastError && !delivery.lastResponseStatus ? styles.error : ""}`}
                        >
                          {response}
                        </td>
                        <td className={`${table.nowrap} ${styles.hideNarrow}`}>{formatDateTime(delivery.createdAt)}</td>
                      </tr>
                    );
                  })}
                </tbody>
              </table>
            </div>
            {deliveries.data.length === DELIVERY_LIMIT && (
              <p className="muted gap-top">Showing the latest {DELIVERY_LIMIT}. Filter by status or endpoint to narrow down.</p>
            )}
          </>
        )}
      </section>
    </>
  );
}
