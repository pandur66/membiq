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

## Spike result (M1, 2026-12-03) — CONFIRMED
Validated against Spring Security 7.2.0 (`TotpFactorSpikeTests`, 5 tests, no database needed):
- `FactorGrantedAuthority.fromAuthority("FACTOR_TOTP")` (also `withFactor(..)`) creates a custom factor; the reference docs do
  not describe this, the API was confirmed in the jar and by test.
- `AuthorizationManagerFactories.multiFactor().requireFactors("FACTOR_PASSWORD", "FACTOR_TOTP").build()` then
  `.access(mfa.hasRole("ADMIN"))` rejects a password-only session and still enforces the role on top of the factors.
- `exceptionHandling(e -> e.defaultDeniedHandlerForMissingAuthority(entryPoint, "FACTOR_TOTP"))` routes the missing-factor
  denial to a custom `AuthenticationEntryPoint`, which writes `401 {"code":"MFA_REQUIRED"}` for the SPA. Anonymous requests get
  `401 {"code":"UNAUTHENTICATED"}` through `authenticationEntryPoint`.
- The challenge endpoint re-creates the `Authentication` with the existing authorities plus `FACTOR_TOTP` and saves it with the
  `SecurityContextRepository` (the docs give no guidance on this step). `DaoAuthenticationProvider` adds `FACTOR_PASSWORD`.
- Caveat: Spring's `AuthenticationException`/`AccessDenied` flow is only exercised here in MockMvc; the application tests in M1
  repeat the checks against the real filter chain.

Finding while integrating (M1): an explicit `accessDeniedHandler(...)` **overrides** `defaultDeniedHandlerForMissingAuthority`
(independent of call order; tested). Because the API must answer CSRF and role failures in the §9.8 JSON format, the application
uses one explicit `AccessDeniedHandler` that decides between `CSRF_INVALID`, `MFA_REQUIRED` (signed-in administrator without the
TOTP factor while MFA is required or enrolled) and `FORBIDDEN`. `requireFactors(...).when(...)` is still what enforces the factor.
The conditional `when` predicate (`mfa-required || user enrolled`) was confirmed to apply the factor per user.

Still not verified: session fixation behaviour when the authentication is upgraded (to be covered by the M1 login tests).
