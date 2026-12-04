# ADR 0009 — Sessions, CSRF, lockout, tenant context and first-OWNER provisioning

Status: Accepted (2026-12-03, Milestone 1) · Plan: D4, D5, D14, D18 · Spec §5.2, §6.4, §6.5, §12 · Builds on ADR 0002 and 0005

## Decisions

**Sessions and CSRF.** Server-side session in a cookie named `MEMBIQ_SESSION` (`HttpOnly`, `Secure`, `SameSite=Lax`, 30 min idle).
`csrf.spa()` issues the `XSRF-TOKEN` cookie (readable by the SPA) and requires it in `X-XSRF-TOKEN` on every mutating request;
`GET /api/v1/auth/session` is public so the SPA obtains the cookie before login. The session id is changed whenever the
authentication changes (login, second factor). Sessions are in memory (single instance, ADR 0005); there is no absolute
lifetime yet. `Lax` rather than `Strict` so links from email still land on a signed-in page.
No CORS configuration: single origin (ADR 0003). Headers: CSP `default-src 'self'`, `Referrer-Policy: no-referrer`,
`X-Frame-Options: DENY`, `Cache-Control: no-store` on API responses.

**Passwords.** Argon2id (`Argon2PasswordEncoder`, BouncyCastle) at the OWASP minimum profile: memory 19 MiB, 2 iterations,
parallelism 1, 16-byte salt, 32-byte hash. Stored as `{argon2}…` through `DelegatingPasswordEncoder`, so parameters can be raised
and old hashes still verify. Policy: 12–128 characters (length-based; the maximum bounds hashing work). Unknown emails get a
dummy hash check so timing does not reveal accounts.

**Lockout (D18).** Five failed passwords *or second-factor codes* lock the account for 15 minutes (counter persisted in
`app_user`, updated atomically). While locked even the correct password is refused (HTTP 423, `ACCOUNT_LOCKED`). Consequence:
once an account has been locked, the response reveals that the account exists; accepted because the prototype requires a visible
lockout message. A reset or a password-reset completion clears the lock. Rate limits (in memory, per instance) sit in front:
login 30/min per address and 10/min per account; forgot-password 10/h per address and 3/15 min per account; reset 20/15 min per address.
The address is the servlet remote address; behind a proxy `server.forward-headers-strategy` must be configured (M7).

**Second factor.** TOTP (RFC 6238, SHA-1, 6 digits, 30 s, ±1 step), secret encrypted with AES-256-GCM (user id as AAD) using
`MEMBIQ_MFA_ENCRYPTION_KEY`; each time step is accepted once (replay guard). 10 recovery codes, single use, stored hashed (Argon2id).
`membiq.security.mfa-required` (default `true`) requires the factor on every `/api/v1/admin/**` call; users who enrolled always need it.
The `prod` profile refuses to start with it off, without the encryption key, or with a non-https public URL.
Lost factor: another OWNER resets it through the API, or an operator runs the procedure in
[`docs/operations/admin-accounts-and-mfa.md`](../../operations/admin-accounts-and-mfa.md). Both are audited and end the user's sessions.

**Session invalidation.** `app_user.session_version` is bumped by password reset and MFA reset; a filter compares it (and the
user's status) on every API request, so those sessions die immediately and disabled users lose access at once.

**Tenant context.** One user belongs to exactly one organisation in M1 (`unique(user_id)` on `organization_user`), so the
organisation resolved from the membership is unambiguous. It is stored in the session principal and read through `CurrentUser`;
no endpoint takes an organisation id. Every tenant-owned query filters by `organization_id`; objects of other tenants answer 404, never 403.
`membership_event` references `(member_id, organization_id)` so the database itself refuses cross-tenant rows.
Multi-organisation users would need an explicit "active organisation" selection and a new ADR.

**First OWNER.** On startup, if no OWNER exists and `MEMBIQ_BOOTSTRAP_OWNER_EMAIL`, `MEMBIQ_BOOTSTRAP_OWNER_PASSWORD` and
`MEMBIQ_BOOTSTRAP_ORGANIZATION_NAME` are set, the organisation and OWNER are created (audited, password validated and hashed,
never logged). When an OWNER exists the variables are ignored with a warning. The owner enrols TOTP at first login; remove the
variables after the first start. Further administrators are invited by an OWNER (`POST /api/v1/admin/users`): the account gets an
unusable random password and a 72 h set-password link.

**Membership status rules.** `ACTIVE → SUSPENDED|EXPIRED|TERMINATED`; `SUSPENDED → ACTIVE|EXPIRED|TERMINATED`;
`EXPIRED → ACTIVE|TERMINATED`; `TERMINATED → ACTIVE` only with a reason (reinstatement). Not specified in SPECIFICATION.md §5.3:
**proposed by the implementation, to be confirmed by the product owner.** The scheduled job that sets `EXPIRED` automatically arrives with D13.

**Audit.** Metadata keys are allowlisted in code (`previousStatus`, `newStatus`, `role`, `fields`, `outcome`, `targetUserId`,
`recoveryCodesRemaining`); free text such as reasons and any personal data are kept out. History tables are ordered by an
identity sequence because timestamps can tie.

## Consequences
- Single instance only: sessions, rate limits and lockout windows of the limiter are per instance (lockout itself is in the database).
- Password-reset and administrator-invitation emails use `EmailSender`. M2 added the contract (provider message id, transient/permanent errors) and the outbox, but **no
  real provider yet**: only a fake (non-prod, optional file outbox) and `DisabledEmailSender` (prod, refuses) exist, so password reset and administrator invitations are not
  usable in production until a provider adapter is configured (ADR 0010).
- SHA-1 TOTP is the interoperable default; changing algorithm needs enrolment changes in authenticator apps.
