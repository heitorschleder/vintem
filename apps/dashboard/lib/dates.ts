/** Dates are shown in the merchant's time zone, set with DASHBOARD_TIME_ZONE (default São Paulo). */
const TIME_ZONE = process.env.DASHBOARD_TIME_ZONE ?? "America/Sao_Paulo";

const FORMAT = new Intl.DateTimeFormat("en-GB", {
  timeZone: TIME_ZONE,
  day: "numeric",
  month: "short",
  year: "numeric",
  hour: "2-digit",
  minute: "2-digit",
  hourCycle: "h23",
});

export function formatDateTime(iso: string): string {
  return FORMAT.format(new Date(iso));
}
