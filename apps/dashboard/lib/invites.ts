export const INVITE_GONE = "This invite link is not valid or has expired. Ask an owner of the account for a new one.";

const TOKEN = /^vi_[A-Za-z0-9_-]{43}$/;

/** Invite tokens are checked before they reach an API path. */
export function isInviteToken(token: string): boolean {
  return TOKEN.test(token);
}
