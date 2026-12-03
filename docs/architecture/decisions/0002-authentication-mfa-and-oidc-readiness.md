# ADR 0002 — Admin authentication, MFA and OIDC readiness

Status: Accepted (2026-12-03) · Plan: D4, D5, D6

## Decision
- App-managed authentication with Spring Security; no Keycloak in the MVP.
- Server-side session cookie (Secure, HttpOnly, SameSite) with `csrf.spa()`; Argon2id password hashing with documented parameters
  (needs BouncyCastle or equivalent — Spring's default encoder is bcrypt).
- TOTP MFA is implemented in **Milestone 1** with enrolment, recovery codes and an audited reset procedure; a production-profile
  guard blocks admin access without a completed TOTP factor.
- Stable UUID user IDs; email is not the identity key. A future `external_identity (provider, subject, user_id)` table is
  documented, not built. No OIDC client/provider or SSO in the MVP.

## Open points
Spring Security 7 has no built-in TOTP factor. A custom `FactorGrantedAuthority` with `requireFactors`, and JSON denial
handling for SPAs, are **unconfirmed** and are spiked at the start of M1 (plan §5.1, §7).
