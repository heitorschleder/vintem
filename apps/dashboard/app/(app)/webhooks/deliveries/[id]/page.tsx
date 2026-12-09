import { Notice, PageHeader, StatusBadge } from "@heitorschleder/trama";
import type { Metadata } from "next";
import Link from "next/link";
import { notFound } from "next/navigation";
import { ViewerNotice } from "@/components/ViewerNotice";
import { api, getMerchant } from "@/lib/api";
import { canChange } from "@/lib/roles";
import { formatDateTime } from "@/lib/dates";
import { isUuid } from "@/lib/ids";
import { ApiError } from "@/lib/payments-client";
import type { DataList, Delivery, WebhookEndpoint } from "@/lib/types";
import { deliveryStatus, lastResponse } from "@/lib/webhooks";
import { RetryDeliveryButton } from "../../RetryDeliveryButton";
import styles from "../../webhooks.module.css";

export const metadata: Metadata = { title: "Webhook delivery" };

async function loadDelivery(id: string): Promise<Delivery> {
  if (!isUuid(id)) notFound();
  try {
    return await api<Delivery>(`/webhook-deliveries/${id}`);
  } catch (error) {
    if (error instanceof ApiError && error.status === 404) notFound();
    throw error;
  }
}

export default async function DeliveryPage({
  params,
  searchParams,
}: {
  params: Promise<{ id: string }>;
  searchParams: Promise<{ retried?: string }>;
}) {
  const { id } = await params;
  const { retried } = await searchParams;
  const [delivery, endpoints, merchant] = await Promise.all([
    loadDelivery(id),
    api<DataList<WebhookEndpoint>>("/webhook-endpoints"),
    getMerchant(),
  ]);
  const endpoint = endpoints.data.find((e) => e.id === delivery.endpointId);
  const shown = deliveryStatus(delivery);
  const attempts = delivery.attempts ?? [];

  return (
    <>
      <PageHeader
        title={delivery.eventType}
        back={{ href: "/webhooks", label: "Webhooks" }}
        linkAs={Link}
        badge={<StatusBadge label={shown.label} tone={shown.tone} icon={shown.icon} />}
      />

      {retried === "1" && (
        <div className="gap-bottom">
          <Notice tone="success">Retry scheduled. The next attempt starts within seconds; reload to follow it.</Notice>
        </div>
      )}

      <section className="tr-panel" aria-labelledby="summary">
        <h2 id="summary" className="tr-visually-hidden">
          Summary
        </h2>
        <dl className="tr-details">
          <dt>Endpoint</dt>
          <dd className="tr-mono">{endpoint?.url ?? "Deleted endpoint"}</dd>
          <dt>Event ID</dt>
          <dd className="tr-mono">{delivery.eventId}</dd>
          <dt>Delivery ID</dt>
          <dd className="tr-mono">{delivery.id}</dd>
          <dt>Created</dt>
          <dd>{formatDateTime(delivery.createdAt)}</dd>
          {delivery.status === "PENDING" && delivery.nextAttemptAt && (
            <>
              <dt>Next attempt</dt>
              <dd>{formatDateTime(delivery.nextAttemptAt)}</dd>
            </>
          )}
          {delivery.completedAt && (
            <>
              <dt>{delivery.status === "SUCCEEDED" ? "Delivered" : "Gave up"}</dt>
              <dd>{formatDateTime(delivery.completedAt)}</dd>
            </>
          )}
        </dl>
      </section>

      {delivery.status === "FAILED" && (
        <section className="tr-section" aria-labelledby="retry">
          <h2 id="retry">Retry</h2>
          <div className="tr-panel tr-stack">
            <p className="tr-muted">
              {endpoint
                ? "Sends the event again now, with 8 new attempts. Receivers should dedupe on the webhook-id header."
                : "This endpoint was deleted, so the delivery cannot be retried."}
            </p>
            {endpoint &&
              (canChange(merchant) ? (
                <RetryDeliveryButton deliveryId={delivery.id} />
              ) : (
                <ViewerNotice>Only owners can retry deliveries.</ViewerNotice>
              ))}
          </div>
        </section>
      )}

      <section className="tr-section" aria-labelledby="attempts">
        <h2 id="attempts">Attempts ({attempts.length})</h2>
        {attempts.length === 0 ? (
          <p className="tr-muted">No attempt yet. The first one starts within seconds of the event.</p>
        ) : (
          <div className="tr-table-wrap">
            <table className="tr-table">
              <thead>
                <tr>
                  <th scope="col">Time</th>
                  <th scope="col">Response</th>
                  <th scope="col" className="tr-num">
                    Duration
                  </th>
                </tr>
              </thead>
              <tbody>
                {attempts.map((attempt, index) => (
                  <tr key={index}>
                    <td className="nowrap">{formatDateTime(attempt.attemptedAt, { seconds: true })}</td>
                    <td className={attempt.responseStatus === null ? styles.error : undefined}>
                      {lastResponse(attempt)}
                    </td>
                    <td className={`tr-num tr-num`}>{attempt.durationMs} ms</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </section>

      <section className="tr-section" aria-labelledby="payload">
        <h2 id="payload">Payload</h2>
        <pre className={`${styles.payload} tr-mono`}>{JSON.stringify(delivery.payload, null, 2)}</pre>
      </section>
    </>
  );
}
