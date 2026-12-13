import { beforeEach, describe, expect, it, vi } from "vitest";
import { ApiError } from "@/lib/payments-client";

const paymentsFetch = vi.fn();
vi.mock("@/lib/payments-client", async (original) => ({
  ...(await original<typeof import("@/lib/payments-client")>()),
  paymentsFetch: (...args: unknown[]) => paymentsFetch(...args),
}));
const revalidatePath = vi.fn();
vi.mock("next/cache", () => ({ revalidatePath: (...args: unknown[]) => revalidatePath(...args) }));

const { payByCard, showPix } = await import("./actions");

const ID = "5f1c0f4e-2d7b-4a43-9a5e-0c1d2e3f4a5b";

function form(fields: Record<string, string>): FormData {
  const data = new FormData();
  for (const [name, value] of Object.entries(fields)) data.set(name, value);
  return data;
}

const CARD = {
  linkId: ID,
  idempotencyKey: "k-1",
  number: "4111 1111 1111 1111",
  expiry: "12/35",
  cvc: "123",
  holderName: "Ana Lima",
};

function result(status: string, declineReason: string | null = null) {
  return { link: { status: status === "CAPTURED" ? "PAID" : "OPEN" }, payment: { status, declineReason, last4: "1111" } };
}

beforeEach(() => {
  paymentsFetch.mockReset();
  revalidatePath.mockReset();
});

describe("showPix", () => {
  it("asks for the Pix charge and refreshes the page", async () => {
    paymentsFetch.mockResolvedValue({});
    const state = await showPix({ status: "idle" }, form({ linkId: ID }));
    expect(paymentsFetch).toHaveBeenCalledWith(null, `/public/payment-links/${ID}/pix`, { method: "POST" });
    expect(revalidatePath).toHaveBeenCalledWith(`/pay/${ID}`);
    expect(state).toEqual({ status: "idle" });
  });

  it("a link that is not an id calls nothing", async () => {
    const state = await showPix({ status: "idle" }, form({ linkId: "../admin" }));
    expect(paymentsFetch).not.toHaveBeenCalled();
    expect(state.status).toBe("error");
  });

  it("a link paid meanwhile just refreshes", async () => {
    paymentsFetch.mockRejectedValue(new ApiError(409, "payment-link-paid", ""));
    const state = await showPix({ status: "idle" }, form({ linkId: ID }));
    expect(state).toEqual({ status: "idle" });
    expect(revalidatePath).toHaveBeenCalledWith(`/pay/${ID}`);
  });
});

describe("payByCard", () => {
  it("sends the card with the form's idempotency key", async () => {
    paymentsFetch.mockResolvedValue(result("CAPTURED"));
    const state = await payByCard({ status: "idle" }, form(CARD));
    expect(paymentsFetch).toHaveBeenCalledWith(null, `/public/payment-links/${ID}/card`, {
      method: "POST",
      idempotencyKey: "k-1",
      body: { card: { number: "4111111111111111", expMonth: 12, expYear: 2035, cvc: "123", holderName: "Ana Lima" } },
    });
    expect(state).toEqual({ status: "idle" });
    expect(revalidatePath).toHaveBeenCalledWith(`/pay/${ID}`);
  });

  it("explains a decline", async () => {
    paymentsFetch.mockResolvedValue(result("DECLINED", "insufficient_funds"));
    const state = await payByCard({ status: "idle" }, form(CARD));
    expect(state).toEqual({
      status: "error",
      message: "The card was declined: insufficient funds. Try another card or pay with Pix.",
    });
  });

  it("says when the capture is still being processed", async () => {
    paymentsFetch.mockResolvedValue(result("AUTHORIZED"));
    const state = await payByCard({ status: "idle" }, form(CARD));
    expect(state).toEqual({
      status: "done",
      message: "Card approved. The payment is being confirmed; this page updates when it is.",
    });
  });

  it("asks for each card field", async () => {
    expect(await payByCard({ status: "idle" }, form({ ...CARD, number: "" }))).toEqual({
      status: "error",
      message: "Enter the card number.",
    });
    expect(await payByCard({ status: "idle" }, form({ ...CARD, expiry: "13/35" }))).toEqual({
      status: "error",
      message: "Enter the expiry as MM/YY, as printed on the card.",
    });
    expect(await payByCard({ status: "idle" }, form({ ...CARD, cvc: "" }))).toEqual({
      status: "error",
      message: "Enter the 3 or 4 digit security code.",
    });
    expect(await payByCard({ status: "idle" }, form({ ...CARD, holderName: " " }))).toEqual({
      status: "error",
      message: "Enter the name on the card.",
    });
    expect(paymentsFetch).not.toHaveBeenCalled();
  });

  it("a link paid meanwhile just refreshes", async () => {
    paymentsFetch.mockRejectedValue(new ApiError(409, "payment-link-paid", ""));
    expect(await payByCard({ status: "idle" }, form(CARD))).toEqual({ status: "idle" });
  });

  it("shows other refusals", async () => {
    paymentsFetch.mockRejectedValue(new ApiError(422, "validation", "card.number fails the Luhn check"));
    expect(await payByCard({ status: "idle" }, form(CARD))).toEqual({
      status: "error",
      message: "card.number fails the Luhn check",
    });
  });
});
