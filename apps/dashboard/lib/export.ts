import { apiQuery, filterSearch, parseFilters } from "./filters";
import { PAYMENTS_BASE_URL } from "./payments-client";

const UNAVAILABLE = "The payments service did not answer. Try the export again in a minute.";
const INVALID_FILTERS = "Some filters in the address are not valid. Go back to Payments and pick them again.";

function text(status: number, body: string): Response {
  return new Response(body, { status, headers: { "Content-Type": "text/plain; charset=utf-8" } });
}

function redirect(location: string): Response {
  // Relative: behind Docker, the request URL carries the container's own address.
  return new Response(null, { status: 303, headers: { Location: location } });
}

/**
 * The CSV download of the payments list: the same filters as the list (local dates, method, status),
 * passed to GET /payments/export and streamed back without buffering. Framework-free so it can be
 * tested against a plain HTTP server; the route handler binds it to the session cookie.
 */
export async function exportResponse(
  token: string | null,
  search: URLSearchParams,
  options: { timeZone: string; today: string; baseUrl?: string },
): Promise<Response> {
  if (!token) return redirect("/login");
  if (!token.startsWith("vs_")) return redirect("/session/end?reason=session-ended");
  const { filters, problem, invalid } = parseFilters(Object.fromEntries(search));
  // The list page drops unknown filters and says so; a download cannot show that note, so it refuses instead.
  if (invalid) return text(400, INVALID_FILTERS);
  if (problem) return text(400, problem);
  const query = apiQuery(filters, options.timeZone);
  // The CSV writes created_at as local date and time (dd/mm/aaaa hh:mm:ss) in the dashboard's zone.
  query.set("timeZone", options.timeZone);

  let upstream: Response;
  try {
    upstream = await fetch(`${options.baseUrl ?? PAYMENTS_BASE_URL}/payments/export?${query}`, {
      headers: { Authorization: `Bearer ${token}`, Accept: "text/csv" },
      cache: "no-store",
    });
  } catch (cause) {
    console.error(`[dashboard] export failed: ${cause instanceof Error ? cause.message : String(cause)}`);
    return text(502, UNAVAILABLE);
  }
  if (upstream.status === 401) return redirect("/session/end?reason=session-ended");
  if (!upstream.ok || !upstream.body) {
    console.error(`[dashboard] export failed: payments API ${upstream.status} for ${filterSearch(filters) || "no filters"}`);
    await upstream.body?.cancel();
    return text(502, UNAVAILABLE);
  }

  const filename = `vintem-payments-${filters.from ?? "all"}-to-${filters.to ?? options.today}.csv`;
  return new Response(upstream.body, {
    status: 200,
    headers: {
      "Content-Type": "text/csv; charset=utf-8",
      "Content-Disposition": `attachment; filename="${filename}"`,
      "Cache-Control": "no-store",
    },
  });
}
