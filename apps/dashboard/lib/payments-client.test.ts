import { createServer, type IncomingMessage, type Server, type ServerResponse } from "node:http";
import type { AddressInfo } from "node:net";
import { afterAll, beforeAll, describe, expect, it } from "vitest";
import { ApiError, paymentsFetch } from "./payments-client";

type Handler = (req: IncomingMessage, body: string, res: ServerResponse) => void;

let server: Server;
let handler: Handler = (_req, _body, res) => res.end();
let baseUrl: string;

beforeAll(async () => {
  server = createServer((req, res) => {
    let body = "";
    req.on("data", (chunk: Buffer) => (body += chunk.toString()));
    req.on("end", () => handler(req, body, res));
  });
  await new Promise<void>((resolve) => server.listen(0, "127.0.0.1", resolve));
  baseUrl = `http://127.0.0.1:${(server.address() as AddressInfo).port}`;
});

afterAll(() => new Promise<void>((resolve) => server.close(() => resolve())));

const KEY = "vk_test_abcdefghijklmnopqrstuvwxyz012345";

describe("paymentsFetch", () => {
  it("sends the bearer key, the idempotency key and a JSON body", async () => {
    let seen: { auth?: string; idem?: string; type?: string; method?: string; url?: string; body?: string } = {};
    handler = (req, body, res) => {
      seen = {
        auth: req.headers.authorization,
        idem: req.headers["idempotency-key"] as string,
        type: req.headers["content-type"],
        method: req.method,
        url: req.url,
        body,
      };
      res.writeHead(201, { "content-type": "application/json" }).end('{"id":"p1"}');
    };

    const result = await paymentsFetch<{ id: string }>(KEY, "/payments/p1/refunds", {
      method: "POST",
      body: { amountMinor: 2000 },
      idempotencyKey: "form-123",
      baseUrl,
    });

    expect(result).toEqual({ id: "p1" });
    expect(seen).toEqual({
      auth: `Bearer ${KEY}`,
      idem: "form-123",
      type: "application/json",
      method: "POST",
      url: "/payments/p1/refunds",
      body: '{"amountMinor":2000}',
    });
  });

  it("parses problem+json into ApiError", async () => {
    handler = (_req, _body, res) =>
      res.writeHead(422, { "content-type": "application/problem+json" }).end(
        JSON.stringify({
          type: "https://vintem.dev/problems/insufficient-balance",
          status: 422,
          detail: "the merchant wallet cannot cover this refund",
        }),
      );

    const error = await paymentsFetch(KEY, "/x", { baseUrl }).catch((e: unknown) => e);

    expect(error).toBeInstanceOf(ApiError);
    expect(error).toMatchObject({
      status: 422,
      type: "insufficient-balance",
      detail: "the merchant wallet cannot cover this refund",
    });
  });

  it("returns undefined for 204", async () => {
    handler = (_req, _body, res) => res.writeHead(204).end();

    await expect(paymentsFetch(KEY, "/api-keys/k1", { method: "DELETE", baseUrl })).resolves.toBeUndefined();
  });

  it("maps a non-problem error body to type unknown", async () => {
    handler = (_req, _body, res) => res.writeHead(502, { "content-type": "text/html" }).end("<html>bad gateway</html>");

    const error = await paymentsFetch(KEY, "/x", { baseUrl }).catch((e: unknown) => e);

    expect(error).toMatchObject({ status: 502, type: "unknown" });
  });

  it("api client maps connection failure to ApiError unavailable", async () => {
    const closed = createServer();
    await new Promise<void>((resolve) => closed.listen(0, "127.0.0.1", resolve));
    const port = (closed.address() as AddressInfo).port;
    await new Promise<void>((resolve) => closed.close(() => resolve()));

    const error = await paymentsFetch(KEY, "/x", { baseUrl: `http://127.0.0.1:${port}` }).catch((e: unknown) => e);

    expect(error).toBeInstanceOf(ApiError);
    expect(error).toMatchObject({ status: 0, type: "unavailable" });
  });

  it("sends no Authorization header without a token", async () => {
    let auth: string | undefined = "unset";
    handler = (req, _body, res) => {
      auth = req.headers.authorization;
      res.writeHead(201, { "content-type": "application/json" }).end("{}");
    };

    await paymentsFetch(null, "/sessions", { method: "POST", body: {}, baseUrl });

    expect(auth).toBeUndefined();
  });

  it("reads Retry-After into the error", async () => {
    handler = (_req, _body, res) => {
      res
        .writeHead(429, { "content-type": "application/problem+json", "retry-after": "840" })
        .end('{"type":"https://vintem.dev/problems/too-many-attempts","detail":"wait"}');
    };

    await expect(paymentsFetch(null, "/sessions", { method: "POST", body: {}, baseUrl })).rejects.toMatchObject({
      status: 429,
      type: "too-many-attempts",
      retryAfterSeconds: 840,
    });
  });
});
