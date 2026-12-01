import type { IconComponent, Tone } from "@heitorschleder/trama";
import { Clock, RotateCw } from "lucide-react";
import type { DeliveryStatus } from "./types";

/** A pending delivery that already failed at least once is being retried with backoff. */
export function deliveryStatus(delivery: { status: DeliveryStatus; attemptCount: number }): {
  label: string;
  tone: Tone;
  icon?: IconComponent;
} {
  switch (delivery.status) {
    case "SUCCEEDED":
      return { label: "Succeeded", tone: "success" };
    case "FAILED":
      return { label: "Failed", tone: "danger" };
    case "PENDING":
      return delivery.attemptCount > 0
        ? { label: "Retrying", tone: "warning", icon: RotateCw }
        : { label: "Pending", tone: "info", icon: Clock };
  }
}

/** What the endpoint answered: an HTTP status, or why there was no answer. */
export function lastResponse(attempt: { responseStatus: number | null; error: string | null }): string {
  if (attempt.responseStatus !== null) return `HTTP ${attempt.responseStatus}`;
  return attempt.error ?? "—";
}
