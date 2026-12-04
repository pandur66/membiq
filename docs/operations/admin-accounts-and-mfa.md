# Administrator accounts and MFA (Milestone 1)

Decisions: [ADR 0002](../architecture/decisions/0002-authentication-mfa-and-oidc-readiness.md),
[ADR 0009](../architecture/decisions/0009-sessions-lockout-and-first-owner.md).

## Required secrets and settings

| Variable | Purpose |
| --- | --- |
| `MEMBIQ_MFA_ENCRYPTION_KEY` | Base64 of 32 random bytes (`openssl rand -base64 32`); encrypts TOTP secrets. **Required in `prod`.** Losing it makes every enrolled factor unusable (all users would need an MFA reset); changing it has the same effect. Keep it in the secret manager. |
| `MEMBIQ_PUBLIC_BASE_URL` | Origin used in email links. Must be `https://…` in `prod`. |
| `MEMBIQ_MFA_REQUIRED` | `true` by default. `false` is for local development only; the `prod` profile refuses to start with it. |
| `SPRING_PROFILES_ACTIVE=prod` | Enables the production guard and disables OpenAPI. |

The local-development defaults in `application.yml` (encryption key, database password) are not secrets and must never be used elsewhere.

## Creating the first OWNER

1. Set `MEMBIQ_BOOTSTRAP_OWNER_EMAIL`, `MEMBIQ_BOOTSTRAP_OWNER_PASSWORD` (12–128 characters) and
   `MEMBIQ_BOOTSTRAP_ORGANIZATION_NAME` (optionally `MEMBIQ_BOOTSTRAP_OWNER_DISPLAY_NAME`) for the first start only.
2. Start the application. The log shows `Bootstrap OWNER created (user id …)`; the password is never logged.
3. **Remove the variables** and restart. While an OWNER exists they are ignored (a warning is logged if they remain).
4. Sign in at `/admin/`, enrol the authenticator app and store the 10 recovery codes safely.
5. Change the password through the "forgot password" flow once an `EmailSender` provider adapter is configured (none exists yet, see [`imports-and-invitations.md`](imports-and-invitations.md)), or choose a strong value from the start.

Further administrators: an OWNER uses the **Utilizadores** screen (`/admin/users`, invites ADMINs and resets MFA) or calls `POST /api/v1/admin/users` (`email`, `displayName`, `role` = `ADMIN` or `OWNER`). The person receives a
set-password link (72 h, single use). Until an `EmailSender` provider adapter is configured the email goes to the fake sender (non-prod) or is refused (prod: `DisabledEmailSender`; the set-password link is not delivered), so create
production administrators only after the email provider is configured.

## Lost authenticator device

**Another OWNER is available:** `POST /api/v1/admin/users/{userId}/mfa/reset` (OWNER only, not for yourself). The target's sessions end
at once, TOTP and recovery codes are deleted, an `MFA_RESET` audit event records actor and target, and the user enrols again at the next login.
The user may also use one of their recovery codes to sign in meanwhile.

**No other OWNER (operator procedure):**
1. Verify the person's identity out of band and record who asked, who approved and when.
2. Start the application once with `MEMBIQ_OPERATIONS_MFA_RESET_EMAIL=<user email>`. An `MFA_RESET_BY_OPERATOR` audit event
   (no actor) is written and the log shows the user id.
3. Remove the variable and restart. The user signs in and enrols again.

## Password reset

`POST /api/v1/auth/password/forgot` always answers `202`. A token (256 bit, valid 30 min, single use, only its SHA-256 stored) is emailed as
`<base>/admin/reset-password#token=…`; the fragment is not sent to servers or logs. Completing a reset ends all of the user's sessions and clears
any lockout; MFA stays enabled.

## Lockout

Five failed passwords or second-factor codes lock the account for 15 minutes. It clears by waiting, or by completing a password reset.
Audit events `LOGIN_FAILED`, `ACCOUNT_LOCKED`, `MFA_CHALLENGE_FAILED` show the pattern (without the submitted values).

## Local development

Mail goes to an in-memory fake. To read reset/invitation links locally set `MEMBIQ_MAIL_FAKE_OUTBOX_DIR=/some/dir`: each message is written there
as a text file (never to the log). Tests can compute valid TOTP codes; for manual runs use any RFC 6238 tool with the displayed key.
