# Architecture Decision Records

Decisions D1–D18 were accepted by the product owner on 2026-12-03 (see
[`../../planning/implementation-plan.md`](../../planning/implementation-plan.md) §3). The ADRs below group them and
state context, decision and consequences. New decisions get the next number; superseded ones are marked, not deleted.

| ADR | Title | Plan refs |
| --- | --- | --- |
| [0001](0001-backend-and-frontend-stack.md) | Backend and frontend stack | D1, D2 |
| [0002](0002-authentication-mfa-and-oidc-readiness.md) | Admin authentication, MFA and OIDC readiness | D4, D5, D6 |
| [0003](0003-single-origin-hosting.md) | Single-origin hosting | D3 |
| [0004](0004-import-and-invitation-rules.md) | Import matching, default status and invitation claim flow | D7, D8, D9, D10 |
| [0005](0005-tenancy-and-rate-limiting.md) | Shared-schema tenancy and in-memory rate limiting | D14 (+ spec §6.5) |
| [0006](0006-qr-validation-and-validity.md) | QR payload, replay risk and validity evaluation | D11, D12, D13 |
| [0007](0007-wallet-credentials-and-ownership.md) | Wallet credentials and account ownership | D15, D16 |
| [0008](0008-visual-direction.md) | Visual direction and approved prototype behaviours | D17, D18 |
| [0009](0009-sessions-lockout-and-first-owner.md) | Sessions, CSRF, lockout, tenant context and first-OWNER provisioning | D4, D5, D14, D18 (M1) |
| [0010](0010-csv-import-invitations-and-outbox.md) | CSV import, member invitations, claim session and outbox | D7–D10 (M2) |
| [0011](0011-passes-validation-and-expiry-job.md) | Passes, validation credentials, public validation and the expiry job | D9, D11–D13, D18 (M3) |
