# E8 — Vintém merchant users Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** The merchant dashboard signs in people, not API keys: each merchant has users (email + password,
`OWNER` or `VIEWER`), owners invite others from a Team page, and API keys stay for servers.

**Architecture:** Users, sessions, invites and a per-email sign-in throttle live in the payments service,
next to merchants (it owns tenancy, ADR 0006). The bearer filter accepts either an API key (`vk_test_…`)
or a user session token (`vs_…`), and resolves both to the merchant; a viewer session may only read.
The dashboard keeps the session token (not an API key) in its httpOnly cookie, so ADR 0010's
"production needs option 2" becomes the design (new ADR 0021). Invites are links shown once to the
owner (sandbox: no e-mail), accepted on a public dashboard page.

**Tech Stack:** Spring Boot 3.5 / Java 21 / Postgres 16 / Flyway, `spring-security-crypto` BCrypt (as the
wallet), Next.js 16 + trama + lucide-react, Vitest, Playwright.

**Spec:** `docs/superpowers/plans/2026-11-29-roadmap-backlog.md` item E8; `docs/DESIGN-RULES.md`.

## Global Constraints

- Java 21, Spring Boot 3.x, Postgres 16; dashboard Next.js + TypeScript strict, build with Node 22.
- Public text in English; `docs/how-it-works.pt-BR.md` in Portuguese.
- Every commit ends with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.
- Migration **V13**, ADR **0021**. Problem types under `https://vintem.dev/problems/`.
- Icons: lucide-react via trama `Icon`, beside a label or with an accessible name. No new UI library.
- Sample users are labelled sample data in README and seed.

## Review Focus

1. Unknown email vs wrong password: same `401 invalid-credentials`, one BCrypt check each, same lockout. Test in Task 2.
2. A viewer session sending any write (POST/DELETE on payments, keys, webhooks, team) gets `403 forbidden`; sign-out still works. Test in Task 3.
3. Last owner cannot be removed (`409 last-owner`); removing a member ends their sessions at once. Test in Task 4.
4. Invite token reuse: accepted or revoked or expired invite → `404 invite-not-found`; inviting an email that already has a user → `409 email-taken`. Test in Task 4.
5. Dashboard: a 401 from the API (removed user, expired session) ends the cookie session and lands on `/login?reason=session-ended`, never a 500. Test in Task 6.

---

## Payments (`services/payments`, branch `e8-merchant-users`)

### Task 1: Schema, tokens, properties

**Files:**
- Create: `src/main/resources/db/payments/V13__merchant_users.sql`
- Create: `src/main/java/dev/vintem/payments/user/{Role,UserTokens,UserProperties,PasswordConfig}.java`
- Modify: `build.gradle.kts` (add `org.springframework.security:spring-security-crypto`), `payments.yml` (`vintem.payments.users.*`), `PaymentException` (new factories + `retryAfterSeconds`), `ProblemHandler` (send `Retry-After` when set)
- Test: `src/test/java/dev/vintem/payments/user/UserTokensTest.java`

```sql
CREATE TABLE merchant_user (id UUID PRIMARY KEY, merchant_id UUID NOT NULL REFERENCES merchant (id),
  email TEXT NOT NULL UNIQUE, name TEXT NOT NULL, role TEXT NOT NULL CHECK (role IN ('OWNER', 'VIEWER')),
  password_hash TEXT NOT NULL, created_at TIMESTAMPTZ NOT NULL);
CREATE INDEX merchant_user_merchant ON merchant_user (merchant_id);
CREATE TABLE user_session (id UUID PRIMARY KEY, user_id UUID NOT NULL REFERENCES merchant_user (id) ON DELETE CASCADE,
  token_hash TEXT NOT NULL UNIQUE, expires_at TIMESTAMPTZ NOT NULL, created_at TIMESTAMPTZ NOT NULL);
CREATE INDEX user_session_expiry ON user_session (expires_at);
CREATE TABLE merchant_invite (id UUID PRIMARY KEY, merchant_id UUID NOT NULL REFERENCES merchant (id),
  email TEXT NOT NULL, role TEXT NOT NULL CHECK (role IN ('OWNER', 'VIEWER')), token_hash TEXT NOT NULL UNIQUE,
  invited_by UUID REFERENCES merchant_user (id) ON DELETE SET NULL, created_at TIMESTAMPTZ NOT NULL,
  expires_at TIMESTAMPTZ NOT NULL, UNIQUE (merchant_id, email));
CREATE TABLE user_sign_in_throttle (email_hash TEXT PRIMARY KEY, failed_sign_ins INT NOT NULL,
  locked_until TIMESTAMPTZ, last_failed_at TIMESTAMPTZ);
```

**Interfaces — Produces:**
- `enum Role { OWNER, VIEWER }`.
- `UserTokens.session()` → `"vs_"` + 32 random bytes base64url; `UserTokens.invite()` → `"vi_"` + same; `looksLikeSession(String)`, `looksLikeInvite(String)` (prefix + length 46); `hash(String): String` hex SHA-256; `normalizeEmail(String)` = `strip().toLowerCase(Locale.ROOT)`.
- `@ConfigurationProperties("vintem.payments.users") record UserProperties(Duration sessionTtl /*8h*/, Duration inviteTtl /*7d*/, int maxFailedSignIns /*5*/, Duration lockout /*15m*/, int bcryptStrength /*10*/)`; tests set strength 4.
- `PaymentException`: `invalidCredentials()` 401 `invalid-credentials`; `tooManyAttempts(Duration)` 429 `too-many-attempts` + Retry-After seconds; `forbidden(String)` 403 `forbidden`; `emailTaken(String)` 409 `email-taken`; `inviteNotFound()` 404 `invite-not-found`; `memberNotFound(UUID)` 404 `member-not-found`; `lastOwner()` 409 `last-owner`; `sessionRejected()` 401 `unauthenticated` with `Bearer` challenge.

- [ ] Step 1: `UserTokensTest`: tokens carry their prefix, are 46 chars, differ per call, `looksLikeSession` rejects an invite token and vice versa, `normalizeEmail(" Ana@Example.COM ")` is `ana@example.com`. Run `./gradlew :services:payments:test --tests '*UserTokensTest'` → FAIL.
- [ ] Step 2: Implement the files above; migration applies (`PaymentsApplicationTest` green).
- [ ] Step 3: Same command → PASS. Commit `payments: schema and tokens for merchant users`.

### Task 2: Sign-in, sessions, the bearer filter

**Files:**
- Create: `user/{MerchantUser,UserRepository,UserSessionRepository,UserSignInThrottleRepository,SessionService,SessionController}.java`
- Rename+modify: `merchant/ApiKeyAuthFilter.java` → `merchant/MerchantAuthFilter.java`; `merchant/CurrentMerchant.java` (add `CALLER` attribute and `sealed interface Caller { record ApiKey(String hash); record User(UUID userId, UUID sessionId, Role role) }`)
- Modify: `merchant/MerchantController.java` (`MerchantView` gains `UserView user`, `apiKeyId` null for sessions)
- Test: `user/SessionApiTest.java`, `user/SignInThrottleTest.java`; existing `AuthenticationTest`, `MerchantControllerTest` stay green.

**Interfaces — Produces:**
- `POST /sessions` `{email, password}` (public) → `201 {token, expiresAt, user: {id, name, email, role}, merchant: {id, name}}`; bad → `401 invalid-credentials`; locked → `429 too-many-attempts`.
- `DELETE /sessions/current` (session bearer) → `204`; with an API key → `403 forbidden`.
- `record UserView(UUID id, String name, String email, Role role)`.
- `SessionService.signIn(email, password): Created`, `signOut(UUID sessionId)`, `resolve(String token): Optional<Resolved(MerchantUser user, UUID sessionId)>` (expired → empty).
- `UserRepository.insert(MerchantUser, String passwordHash)` returns false on duplicate email; `credentialsByEmail`, `findById`, `listByMerchant`, `countOwners(merchantId)` (`FOR UPDATE` on the owners' rows), `delete(UUID)`.
- Filter: `vs_` bearer → session; else API key as today. Sets `CurrentMerchant.ATTRIBUTE`, `CALLER`, and `KEY_HASH` (keys only). Public: `POST /sessions`, `/invites/**`. Viewer and not `GET`/`HEAD`/`OPTIONS` and not `DELETE /sessions/current` → `403 forbidden` "viewers can see the dashboard but not change anything; ask an owner".

- [ ] Step 1: `SessionApiTest`: `signInReturnsASessionThatReadsTheMerchant` (session token on `GET /merchant` → merchant name, `user.role`, `apiKeyId` null; `GET /payments` 200); `emailIsNormalized`; `wrongPasswordAndUnknownEmailAreTheSame401`; `signOutEndsTheSession`; `expiredSessionIs401` (`MutableClock` + 8h1m); `apiKeyCannotSignOut` (403). `SignInThrottleTest`: `fifthFailureLocks` (5×401 then 429 with `Retry-After` ≤ 900, also with the right password), `unknownEmailLocksToo`, `successResetsFailures`, `lockLiftsAfterLockout`. Users are created with a test helper `TestUsers.owner(http, merchant)` that goes through Task 4's admin invite — until Task 4 exists, insert with `UserRepository` + `BCryptPasswordEncoder`. Run → FAIL.
- [ ] Step 2: Implement; `SessionService` mirrors the wallet's (`TransactionTemplate`, outcome thrown after commit, dummy BCrypt hash for unknown/locked).
- [ ] Step 3: `./gradlew :services:payments:test` → PASS. Commit.

### Task 3: Viewer is read-only

**Files:** Test: `user/RoleTest.java` (filter rule from Task 2).

- [ ] Step 1: `RoleTest`: `viewerReadsEverything` (GET `/payments`, `/api-keys`, `/webhooks/endpoints`, `/team` → 200); `viewerCannotWrite` (POST `/payments/pix`, POST `/api-keys`, DELETE `/api-keys/{id}`, POST `/team/invites` → 403 `forbidden`); `viewerCanSignOut` (204); `ownerCanWrite` (POST `/api-keys` 201). Run → FAIL only where Task 2 missed; fix; PASS. Commit.

### Task 4: Team and invites

**Files:**
- Create: `user/{Invite,InviteRepository,TeamService,TeamController,InviteController,UserRetention}.java`
- Modify: `merchant/AdminController.java` (`CreateMerchantRequest` optional `@Email ownerEmail`; response `CreatedMerchant` gains nullable `ownerInvite`), `merchant/MerchantService.java`
- Modify: `src/main/resources/db/payments-seed/R__sandbox_merchant.sql` (two sample users)
- Test: `user/TeamApiTest.java`, `user/UserRetentionTest.java`; `TestUsers` helper in test root.

**Interfaces — Produces:**
- `GET /team` (session only, API key → 403) → `{members: [{id, name, email, role, createdAt, you}], invites: [{id, email, role, createdAt, expiresAt}]}`.
- `POST /team/invites` `{email, role}` (owner) → `201 IssuedInvite {id, email, role, expiresAt, token}`; same email re-invited replaces the pending invite; email already a user → `409 email-taken`.
- `DELETE /team/invites/{id}` → 204 (another merchant's → 404 `invite-not-found`).
- `DELETE /team/members/{id}` → 204, deletes the user (sessions cascade); last owner → `409 last-owner`; other merchant's → 404 `member-not-found`.
- `GET /invites/{token}` (public) → `{merchantName, email, role, expiresAt}`; unknown/expired → 404 `invite-not-found`.
- `POST /invites/{token}/accept` `{name (1–120), password (10–128)}` → `201` same body as `POST /sessions` (signed in); invite deleted in the same transaction; email taken meanwhile → 409.
- Admin: `ownerEmail` set → `ownerInvite` is an `IssuedInvite` with role `OWNER`.
- `UserRetention.prune()` deletes expired sessions, expired invites and throttle rows idle for 24 h; scheduled with `vintem.payments.retention.interval`.
- Seed: `owner@padaria.example` / `sandbox-owner-1` (OWNER, "Marta Souza (sample)"), `viewer@padaria.example` / `sandbox-viewer-1` (VIEWER, "Caio Lima (sample)"), BCrypt cost 10 hashes computed once and committed.

- [ ] Step 1: `TeamApiTest`: `ownerInvitesAndTheInviteeJoins` (invite → GET preview → accept → session works with role VIEWER; token then 404); `inviteIsShownOnceAndStoredHashed` (`/team` has no `token`; DB has no token text); `reinviteReplacesThePendingInvite`; `invitingAnExistingUserIs409`; `expiredInviteIs404`; `revokedInviteIs404`; `removingAMemberEndsTheirSession`; `lastOwnerCannotBeRemoved`; `otherMerchantsMembersAndInvitesAre404`; `apiKeyCannotManageTheTeam` (403); `adminCreatesMerchantWithOwnerInvite`; `sampleOwnerSignsIn` (seed). `UserRetentionTest`: expired session/invite and idle throttle rows go, live ones stay. Run → FAIL.
- [ ] Step 2: Implement. Accept locks the invite row (`SELECT … FOR UPDATE`) so a double submit creates one user.
- [ ] Step 3: `./gradlew :services:payments:test` → PASS. Regenerate OpenAPI: `./gradlew :services:payments:updateOpenApi`, re-run → PASS. Commit.

## Dashboard (`apps/dashboard`)

### Task 5: Sign in with email and password; session token in the cookie

**Files:** Modify `lib/session.ts` (cookie holds `vs_` token; reasons `session-ended`, `signed-out`; rename `readApiKey/requireApiKey/startSession(token)` → `readSessionToken/requireSessionToken/startSession`), `lib/api.ts`, `lib/payments-client.ts` (`paymentsFetch(token: string | null, …)`), `lib/types.ts`, `app/login/*`, `app/(app)/actions.ts` (sign-out calls `DELETE /sessions/current`, ignores its failure), `app/(app)/api-keys/actions.ts` (drop own-key revoke logic), `app/session/end/route.ts`, `app/(app)/layout.tsx` (user name, avatar and role under the merchant). Tests: `app/login/actions.test.ts`, `app/(app)/api-keys/actions.test.ts`, `app/session/end/route.test.ts`, `lib/api.test.ts`.

- `signIn` action: email + password → `POST /sessions` without bearer; 401 → "Email or password is wrong."; 429 → "Too many failed sign-ins. Try again in N minutes." (N from `Retry-After`, carried on `ApiError.retryAfter`); success → cookie with the token, `maxAge` until `expiresAt`, redirect `/payments`.

- [ ] Step 1: Update tests (login success/401/429/blank fields; revoke no longer ends the session; 401 redirects to `session-ended`). `npm test` → FAIL.
- [ ] Step 2: Implement. Step 3: `npm test && npm run lint && npm run typecheck` → PASS. Commit.

### Task 6: Roles in the UI, Team page, invite page

**Files:** Create `lib/roles.ts` (`canChange(merchant: MerchantView): boolean` = role OWNER), `components/ViewerNotice.tsx`, `app/(app)/team/{page.tsx,actions.ts,actions.test.ts,InviteForm.tsx,RemoveMemberButton.tsx,RevokeInviteButton.tsx,team.module.css}`, `app/invite/[token]/{page.tsx,actions.ts,actions.test.ts,AcceptInviteForm.tsx}`. Modify `NavLinks.tsx` (Team, `Users` icon), payment detail, api-keys and webhooks pages (hide write controls for viewers and show `ViewerNotice`).

- Team page: members table (avatar, name, email, role badge, joined, "Remove" for owners except own row), pending invites table (email, role, expires, "Revoke"), invite form (email, role select Viewer/Owner) for owners. After invite: a notice with the link `${window.location.origin}/invite/<token>` in a read-only input and a Copy button; "Shown once. Send it to the person; it expires in 7 days."
- Invite page: "Join <merchant> on Vintém" with email and role shown; fields name, password (min 10); invalid → "This invite link is not valid or has expired. Ask an owner of the account for a new one."
- `inviteMember`, `revokeInvite`, `removeMember`, `acceptInvite` actions with the existing `ActionResult` helpers; `acceptInvite` starts the session and redirects to `/payments`.

- [ ] Step 1: Action tests (`inviteMember` validates email and role and returns the token only in the result; `removeMember` maps `last-owner` to "An account needs at least one owner."; `acceptInvite` validates password length, maps 404/409). `npm test` → FAIL.
- [ ] Step 2: Implement. Step 3: unit tests, lint, typecheck, `next build` (Node 22) → PASS. Commit.

### Task 7: E2E, screenshots, docs

**Files:** `e2e/sandbox.ts` (`createMerchant` creates with `ownerEmail` and accepts the invite via API, returns `{key, email, password}`; `signIn(page, email, password)`), `e2e/dashboard.spec.ts`, new `e2e/team.spec.ts` (owner invites viewer → viewer accepts in a second context → viewer sees no Refund button and the viewer notice → owner removes viewer → viewer's next page is `/login?reason=session-ended`), `e2e/screenshots.spec.ts` + demo spec (sign in with the sample owner; new Team screenshot 390/1440), `README.md`, `docs/adr/0021-merchant-users.md` (supersedes ADR 0010's sign-in part), `docs/adr/0010-merchant-dashboard.md` (status note), `docs/how-it-works.pt-BR.md`, `docs/openapi/payments.json`.

- [ ] Step 1: Stack up as a separate compose project (`docker compose -p vintem-e8 up -d --build`), `npm run e2e` → PASS; screenshots at 390 and 1440 inspected.
- [ ] Step 2: Docs. Full suite: `./gradlew test` and dashboard `npm test`, lint, typecheck, build. Commit.

## Vitrine (`vitrine`, separate small PR after vintem)

- [ ] README sign-in table: dashboard row shows the sample owner email/password instead of the API key. Branch `e8-dashboard-users`; PR body says merge after vintem's.
