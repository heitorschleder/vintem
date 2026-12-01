/** Dates are shown in the merchant's time zone, set with DASHBOARD_TIME_ZONE (default São Paulo). */
export const TIME_ZONE = process.env.DASHBOARD_TIME_ZONE ?? "America/Sao_Paulo";

const OPTIONS: Intl.DateTimeFormatOptions = {
  timeZone: TIME_ZONE,
  day: "numeric",
  month: "short",
  year: "numeric",
  hour: "2-digit",
  minute: "2-digit",
  hourCycle: "h23",
};

const MINUTES = new Intl.DateTimeFormat("en-GB", OPTIONS);
const SECONDS = new Intl.DateTimeFormat("en-GB", { ...OPTIONS, second: "2-digit" });

export function formatDateTime(iso: string, { seconds = false }: { seconds?: boolean } = {}): string {
  return (seconds ? SECONDS : MINUTES).format(new Date(iso));
}
