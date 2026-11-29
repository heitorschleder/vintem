import { beforeEach, describe, expect, it, vi } from "vitest";
import { ApiError } from "@/lib/payments-client";

const api = vi.fn();
vi.mock("@/lib/api", () => ({ api: (...args: unknown[]) => api(...args) }));
vi.mock("next/cache", () => ({ revalidatePath: vi.fn() }));
vi.mock("next/navigation", () => ({
  redirect: (url: string) => {
    throw new Error(`REDIRECT ${url}`);
  },
}));

const { addEndpoint, deleteEndpoint, retryDelivery } = await import("./actions");

const ID = "5f1c0f4e-2d7b-4a43-9a5e-0c1d2e3f4a5b";

function form(fields: Record<string, string>): FormData {
  const data = new FormData();
  for (const [name, value] of Object.entries(fields)) data.set(name, value);
  return data;
}

beforeEach(() => {
  api.mockReset();
});

describe("addEndpoint", () => {
  it("add endpoint returns the secret only in the action result", async () => {
    api.mockResolvedValue({
      id: ID,
      url: "http://host.docker.internal:9000/hooks",
      secret: "whsec_c2VjcmV0",
      createdAt: "2026-11-29T18:00:00Z",
    });

    const result = await addEndpoint({ status: "idle" }, form({ url: " http://host.docker.internal:9000/hooks " }));

    expect(api).toHaveBeenCalledWith("/webhook-endpoints", {
      method: "POST",
      body: { url: "http://host.docker.internal:9000/hooks" },
    });
    expect(result).toEqual({
      status: "created",
      label: "http://host.docker.internal:9000/hooks",
      secret: "whsec_c2VjcmV0",
    });
  });

  it("invalid URL shows the API detail", async () => {
    api.mockImplementation(async () => {
      throw new ApiError(422, "validation", "url must be an absolute http or https URL without user info");
    });

    const result = await addEndpoint({ status: "idle" }, form({ url: "ftp://example" }));

    expect(result).toEqual({
      status: "error",
      message: "url must be an absolute http or https URL without user info",
    });
  });

  it("asks for a URL before calling the API", async () => {
    const result = await addEndpoint({ status: "idle" }, form({ url: "" }));

    expect(result).toEqual({ status: "error", message: "Enter the URL that should receive events." });
    expect(api).not.toHaveBeenCalled();
  });
});

describe("deleteEndpoint", () => {
  it("deletes the endpoint", async () => {
    api.mockResolvedValue(undefined);

    const result = await deleteEndpoint({ status: "idle" }, form({ endpointId: ID }));

    expect(api).toHaveBeenCalledWith(`/webhook-endpoints/${ID}`, { method: "DELETE" });
    expect(result).toEqual({ status: "done", message: "Endpoint deleted. Its pending deliveries are marked failed." });
  });
});

describe("retryDelivery", () => {
  it("schedules a failed delivery now and reopens it with a notice", async () => {
    api.mockResolvedValue({ id: ID, status: "PENDING" });

    await expect(retryDelivery({ status: "idle" }, form({ deliveryId: ID }))).rejects.toThrow(
      `REDIRECT /webhooks/deliveries/${ID}?retried=1`,
    );
    expect(api).toHaveBeenCalledWith(`/webhook-deliveries/${ID}/retry`, { method: "POST" });
  });

  it("retry maps invalid-state to its message", async () => {
    api.mockImplementation(async () => {
      throw new ApiError(409, "invalid-state", "webhook delivery is PENDING");
    });

    const result = await retryDelivery({ status: "idle" }, form({ deliveryId: ID }));

    expect(result).toEqual({
      status: "error",
      message: "Only failed deliveries to an endpoint that still exists can be retried. Reload to see its status.",
    });
  });
});
