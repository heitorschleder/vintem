import { TIME_ZONE } from "@/lib/dates";
import { exportResponse } from "@/lib/export";
import { todayIn } from "@/lib/range";
import { readSessionToken } from "@/lib/session";

/** GET /payments/export?from&to&method&status: the filtered payments list as a CSV download. */
export async function GET(request: Request): Promise<Response> {
  return exportResponse(await readSessionToken(), new URL(request.url).searchParams, {
    timeZone: TIME_ZONE,
    today: todayIn(new Date(), TIME_ZONE),
  });
}
