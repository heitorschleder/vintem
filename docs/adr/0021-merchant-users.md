# 0021 - Dashboard users with roles; API keys stay for servers

- Status: proposed
- Date: 2026-12-08

## Context and problem

The dashboard signed in with an API key and kept it in its session cookie (ADR 0010). Anyone holding
any of the merchant's keys had the whole dashboard, nobody could have read-only access, and a person
leaving meant rotating keys that servers also use. ADR 0010 called this a sandbox shortcut toward
"dashboard users with roles, and the dashboard calling the API with a credential scoped to them".

## Considered options

1. A new identity service for dashboard users. One more container, database and network hop, for a
   tenancy the payments service already owns (ADR 0006).
2. Users in the dashboard (Next.js) with its own database, calling payments with an API key. The
   dashboard would hold a key with full access for every user, so a viewer's limits would live only
   in the dashboard's code.
3. Users, sessions and invites in the payments service; the dashboard sends the user's session token
   as the bearer. Chosen.

## Decision

- **Users** (`merchant_user`) belong to one merchant: e-mail address (unique across merchants,
  compared trimmed and lower-cased), name, BCrypt hash (`spring-security-crypto`, cost 10, as the
  wallet) and a role, `OWNER` or `VIEWER`.
- **Sign-in** is `POST /sessions` with e-mail and password. It returns an opaque token, `vs_` plus 32
  random bytes in base64url, valid for 8 hours; only its SHA-256 is stored. An unknown address and a
  wrong password get the same `401 invalid-credentials` after one BCrypt check each. Five failures in
  a row lock the address typed for 15 minutes (`429 too-many-attempts` with `Retry-After`), whether
  or not a user has it, as the wallet does per CPF (ADR 0011). `DELETE /sessions/current` signs out.
- **One bearer filter, two credentials.** `MerchantAuthFilter` (was `ApiKeyAuthFilter`) reads a `vs_`
  token as a session and anything else as an API key; both resolve to the merchant, so every
  merchant endpoint works for both. The request also carries the caller (API key or user with role).
  `GET /merchant` returns `user` for a session and `apiKeyId` for a key.
- **Viewers only read.** The filter answers `403 forbidden` to any viewer request that is not `GET`,
  `HEAD` or `OPTIONS`, except signing out. The rule sits in one place, so a new write endpoint is
  closed to viewers without anyone remembering to.
- **Team management needs a person.** `GET /team`, `POST /team/invites`, `DELETE /team/invites/{id}`
  and `DELETE /team/members/{id}` answer `403` to an API key: a leaked server key should not be able
  to add a person to the dashboard. Removing a member deletes their sessions (foreign key cascade),
  so their next request is `401`. The last owner cannot be removed (`409 last-owner`), as the last
  API key cannot be revoked.
- **Invites are links.** An owner invites an address with a role and gets back a `vi_` token, shown
  once; the dashboard turns it into `<origin>/invite/<token>`. The sandbox sends no e-mail, so the
  owner passes the link on. It lasts 7 days; inviting the same address again replaces it.
  `GET /invites/{token}` shows the merchant, address and role to whoever holds the link, and
  `POST /invites/{token}/accept` with a name and a password (10 characters to 72 bytes, BCrypt's limit) creates the user,
  deletes the invite and signs the user in, in one transaction that locks the invite row.
- Invite tokens travel in the URL path, so request spans record `/invites/{token}` instead of the
  token, as the database keeps only its hash.
- **The first owner** comes from the operator: `POST /admin/merchants` takes an optional
  `ownerEmail` and then returns `ownerInvite` next to the first API key.
- **The dashboard** keeps the session token in the same `httpOnly`, `SameSite=Strict` cookie
  (`vintem_session`), until the session's `expiresAt`. A `401` ends the cookie session as before.
  Viewers see every page; the forms and buttons they cannot use are replaced by a notice saying so.
- **Retention.** Expired sessions and invites, and throttle rows unlocked and idle for 24 hours, are
  deleted on the retention job's schedule (ADR 0017).
- The sample merchant has an owner (`owner@padaria.example` / `sandbox-owner-1`) and a viewer
  (`viewer@padaria.example` / `sandbox-viewer-1`), seeded with the sample API key.

## Consequences

- API keys no longer open the dashboard. Scripts and servers keep using them unchanged.
- An e-mail address can belong to one merchant only. A person working for two merchants needs two
  addresses; a membership table would lift that when it matters.
- Roles are fixed at invite time. Changing a role means removing and inviting again.
- Sign-in is limited per address, not per client IP. The wallet adds a per-IP limit with Redis
  (ADR 0018); payments has no Redis, so password spraying across many addresses is not limited yet.
- Every dashboard request costs one indexed session lookup joined to the user, as the wallet's do.
- No e-mail verification, password reset or two-factor sign-in: an owner who forgets a password
  needs another owner (or the operator) to invite them again.
