import { createServer, type IncomingMessage, type Server, type ServerResponse } from "node:http";
import type { AddressInfo } from "node:net";
import { afterAll, beforeAll, describe, expect, it } from "vitest";
import { exportResponse } from "./export";

let server: Server;
let handler: (req: IncomingMessage, res: ServerResponse) => void = (_req, res) => res.end();
let baseUrl: string;

beforeAll(async () => {
  server = createServer((req, res) => handler(req, res));
  await new Promise<void>((resolve) => server.listen(0, "127.0.0.1", resolve));
  baseUrl = `http://127.0.0.1:${(server.address() as AddressInfo).port}`;
});

afterAll(() => new Promise<void>((resolve) => server.close(() => resolve())));

const TOKEN = "vs_session_token";
const options = () => ({ baseUrl, timeZone: "America/Sao_Paulo", today: "2026-12-08" });

describe("exportResponse", () => {
  it("asks the API with the filters as instants and streams the CSV back as a download", async () => {
    let seen: { url?: string; auth?: string } = {};
    handler = (req, res) => {
      seen = { url: req.url, auth: req.headers.authorization };
      res.writeHead(200, { "content-type": "text/csv;charset=UTF-8" }).end("id,created_at\r\np1,2026-12-01T12:00:00Z\r\n");
    };

    const response = await exportResponse(TOKEN, new URLSearchParams("from=2026-12-01&to=2026-12-07&method=PIX"), options());

    expect(seen.auth).toBe(`Bearer ${TOKEN}`);
    expect(seen.url).toBe(
      "/payments/export?from=2026-12-01T03%3A00%3A00.000Z&to=2026-12-08T03%3A00%3A00.000Z&method=PIX&timeZone=America%2FSao_Paulo",
    );
    expect(response.status).toBe(200);
    expect(response.headers.get("content-type")).toBe("text/csv; charset=utf-8");
    expect(response.headers.get("content-disposition")).toBe('attachment; filename="vintem-payments-2026-12-01-to-2026-12-07.csv"');
    expect(await response.text()).toBe("id,created_at\r\np1,2026-12-01T12:00:00Z\r\n");
  });

  it("names an unbounded export after today", async () => {
    handler = (_req, res) => res.writeHead(200, { "content-type": "text/csv" }).end("id\r\n");

    const response = await exportResponse(TOKEN, new URLSearchParams(), options());

    expect(response.headers.get("content-disposition")).toBe('attachment; filename="vintem-payments-all-to-2026-12-08.csv"');
  });

  it("sends a visitor without a session to sign in", async () => {
    const response = await exportResponse(null, new URLSearchParams(), options());

    expect(response.status).toBe(303);
    expect(response.headers.get("location")).toBe("/login");
  });

  it("ends a session the API no longer accepts", async () => {
    handler = (_req, res) => res.writeHead(401, { "content-type": "application/problem+json" }).end("{}");

    const response = await exportResponse(TOKEN, new URLSearchParams(), options());

    expect(response.status).toBe(303);
    expect(response.headers.get("location")).toBe("/session/end?reason=session-ended");
  });

  it("refuses filters that do not make sense", async () => {
    const response = await exportResponse(TOKEN, new URLSearchParams("from=2026-12-07&to=2026-12-01"), options());

    expect(response.status).toBe(400);
    expect(await response.text()).toBe("The end date is before the start date.");
  });

  it("refuses an export whose address has filters it does not know, and says how to recover", async () => {
    const response = await exportResponse(TOKEN, new URLSearchParams("status=NOPE"), options());

    expect(response.status).toBe(400);
    expect(await response.text()).toBe("Some filters in the address are not valid. Go back to Payments and pick them again.");
  });

  it("says so when the payments service fails", async () => {
    handler = (_req, res) => res.writeHead(503).end();

    const response = await exportResponse(TOKEN, new URLSearchParams(), options());

    expect(response.status).toBe(502);
    expect(await response.text()).toBe("The payments service did not answer. Try the export again in a minute.");
  });

  it("says so when the payments service cannot be reached", async () => {
    const response = await exportResponse(TOKEN, new URLSearchParams(), { ...options(), baseUrl: "http://127.0.0.1:9" });

    expect(response.status).toBe(502);
  });
});
