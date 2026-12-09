import { beforeEach, describe, expect, it, vi } from "vitest";
import { ApiError } from "@/lib/payments-client";

const api = vi.fn();
vi.mock("@/lib/api", () => ({ api: (...args: unknown[]) => api(...args) }));
vi.mock("next/cache", () => ({ revalidatePath: vi.fn() }));

const { inviteMember, removeMember, revokeInvite } = await import("./actions");

const ID = "5f1c0f4e-2d7b-4a43-9a5e-0c1d2e3f4a5b";

function form(fields: Record<string, string>): FormData {
  const data = new FormData();
  for (const [name, value] of Object.entries(fields)) data.set(name, value);
  return data;
}

beforeEach(() => {
  api.mockReset();
});

describe("inviteMember", () => {
  it("returns the invite token only in the action result", async () => {
    api.mockResolvedValue({ id: ID, email: "caio@example.com", role: "VIEWER", expiresAt: "2026-12-15T20:00:00Z", token: "vi_abc" });

    const result = await inviteMember({ status: "idle" }, form({ email: " caio@example.com ", role: "VIEWER" }));

    expect(api).toHaveBeenCalledWith("/team/invites", { method: "POST", body: { email: "caio@example.com", role: "VIEWER" } });
    expect(result).toEqual({ status: "invited", email: "caio@example.com", role: "VIEWER", expiresAt: "2026-12-15T20:00:00Z", token: "vi_abc" });
  });

  it("checks the e-mail address and role first", async () => {
    expect(await inviteMember({ status: "idle" }, form({ email: "caio", role: "VIEWER" }))).toEqual({
      status: "error",
      message: "Enter the person's e-mail address.",
    });
    expect(await inviteMember({ status: "idle" }, form({ email: "caio@example.com", role: "ADMIN" }))).toEqual({
      status: "error",
      message: "Choose Owner or Viewer.",
    });
    expect(api).not.toHaveBeenCalled();
  });

  it("explains an address that already has a user", async () => {
    api.mockRejectedValue(new ApiError(409, "email-taken", ""));

    expect(await inviteMember({ status: "idle" }, form({ email: "caio@example.com", role: "OWNER" }))).toEqual({
      status: "error",
      message: "This e-mail address already has a Vintém dashboard user.",
    });
  });
});

describe("removeMember", () => {
  it("removes a member", async () => {
    api.mockResolvedValue(undefined);

    expect(await removeMember({ status: "idle" }, form({ userId: ID }))).toEqual({
      status: "done",
      message: "Removed. Their sessions ended.",
    });
    expect(api).toHaveBeenCalledWith(`/team/members/${ID}`, { method: "DELETE" });
  });

  it("explains that the last owner stays", async () => {
    api.mockRejectedValue(new ApiError(409, "last-owner", ""));

    expect(await removeMember({ status: "idle" }, form({ userId: ID }))).toEqual({
      status: "error",
      message: "An account needs at least one owner. Invite another owner before removing this one.",
    });
  });

  it("rejects a malformed id", async () => {
    expect(await removeMember({ status: "idle" }, form({ userId: "x" }))).toEqual({
      status: "error",
      message: "This form is out of date. Reload the page and try again.",
    });
  });
});

describe("revokeInvite", () => {
  it("revokes an invite", async () => {
    api.mockResolvedValue(undefined);

    expect(await revokeInvite({ status: "idle" }, form({ inviteId: ID }))).toEqual({
      status: "done",
      message: "Invite revoked. The link no longer works.",
    });
    expect(api).toHaveBeenCalledWith(`/team/invites/${ID}`, { method: "DELETE" });
  });
});
