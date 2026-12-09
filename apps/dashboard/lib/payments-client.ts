/**
 * HTTP client for the payments API. Framework-free so it can be tested against a plain HTTP
 * server; lib/api.ts binds it to the signed-in session.
 */

export const PAYMENTS_BASE_URL = process.env.PAYMENTS_BASE_URL ?? "http://localhost:8411";
const TIMEOUT_MS = 10_000;
const PROBLEM_TYPE_BASE = "https://vintem.dev/problems/";

/**
 * A failed call. {@code type} is the problem slug ("insufficient-balance"), "unavailable" when the
 * service could not be reached (status 0), or "unknown" when the response was not a problem.
 */
export class ApiError extends Error {
  constructor(
    readonly status: number,
    readonly type: string,
    readonly detail: string,
    /** From the Retry-After header of a 429 or 503, when sent. */
    readonly retryAfterSeconds: number | null = null,
  ) {
    super(`payments API ${status} ${type}${detail ? `: ${detail}` : ""}`);
    this.name = "ApiError";
  }
}

export interface FetchOptions {
  method?: "GET" | "POST" | "DELETE";
  body?: unknown;
  idempotencyKey?: string;
  baseUrl?: string;
}

/** {@code token} is the session token, or null for the public sign-in and invite endpoints. */
export async function paymentsFetch<T>(token: string | null, path: string, options: FetchOptions = {}): Promise<T> {
  const headers: Record<string, string> = { Accept: "application/json" };
  if (token) headers.Authorization = `Bearer ${token}`;
  if (options.body !== undefined) headers["Content-Type"] = "application/json";
  if (options.idempotencyKey) headers["Idempotency-Key"] = options.idempotencyKey;

  let response: Response;
  try {
    response = await fetch(`${options.baseUrl ?? PAYMENTS_BASE_URL}${path}`, {
      method: options.method ?? "GET",
      headers,
      body: options.body === undefined ? undefined : JSON.stringify(options.body),
      cache: "no-store",
      signal: AbortSignal.timeout(TIMEOUT_MS),
    });
  } catch (cause) {
    throw new ApiError(0, "unavailable", cause instanceof Error ? cause.message : String(cause));
  }

  if (response.status === 204) return undefined as T;
  if (response.ok) return (await response.json()) as T;
  throw await toApiError(response);
}

async function toApiError(response: Response): Promise<ApiError> {
  const isProblem = response.headers.get("content-type")?.includes("application/problem+json") ?? false;
  if (!isProblem) return new ApiError(response.status, "unknown", "");
  const problem = (await response.json().catch(() => ({}))) as { type?: unknown; detail?: unknown };
  const type =
    typeof problem.type === "string" && problem.type.startsWith(PROBLEM_TYPE_BASE)
      ? problem.type.slice(PROBLEM_TYPE_BASE.length)
      : "unknown";
  const retryAfter = Number.parseInt(response.headers.get("retry-after") ?? "", 10);
  return new ApiError(
    response.status,
    type,
    typeof problem.detail === "string" ? problem.detail : "",
    Number.isFinite(retryAfter) ? retryAfter : null,
  );
}
