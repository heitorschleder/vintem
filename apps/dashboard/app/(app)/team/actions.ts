"use server";

import { revalidatePath } from "next/cache";
import { done, failed, formText, fromError, type ActionResult } from "@/lib/action-result";
import { api } from "@/lib/api";
import { isUuid } from "@/lib/ids";
import type { IssuedInvite, Role } from "@/lib/types";

/** The invite link's token lives only in this result: the page never stores it or puts it in a URL. */
export type InviteResult =
  | ActionResult
  | { status: "invited"; email: string; role: Role; expiresAt: string; token: string };

const EMAIL = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;
const ROLES: ReadonlySet<string> = new Set(["OWNER", "VIEWER"]);

export async function inviteMember(_previous: InviteResult, form: FormData): Promise<InviteResult> {
  const email = formText(form, "email");
  const role = formText(form, "role");
  if (!EMAIL.test(email) || email.length > 254) return failed("Enter the person's e-mail address.");
  if (!ROLES.has(role)) return failed("Choose Owner or Viewer.");
  try {
    const invite = await api<IssuedInvite>("/team/invites", { method: "POST", body: { email, role } });
    revalidatePath("/team");
    return { status: "invited", email: invite.email, role: invite.role, expiresAt: invite.expiresAt, token: invite.token };
  } catch (error) {
    return fromError(error);
  }
}

export async function revokeInvite(_previous: ActionResult, form: FormData): Promise<ActionResult> {
  const inviteId = formText(form, "inviteId");
  if (!isUuid(inviteId)) return failed("This form is out of date. Reload the page and try again.");
  try {
    await api<void>(`/team/invites/${inviteId}`, { method: "DELETE" });
  } catch (error) {
    return fromError(error);
  }
  revalidatePath("/team");
  return done("Invite revoked. The link no longer works.");
}

export async function removeMember(_previous: ActionResult, form: FormData): Promise<ActionResult> {
  const userId = formText(form, "userId");
  if (!isUuid(userId)) return failed("This form is out of date. Reload the page and try again.");
  try {
    await api<void>(`/team/members/${userId}`, { method: "DELETE" });
  } catch (error) {
    return fromError(error);
  }
  revalidatePath("/team");
  return done("Removed. Their sessions ended.");
}
