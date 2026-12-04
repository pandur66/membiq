# LayerOne Membiq — Implementation Plan and Decision Log

**Status:** Plan approved by the product owner on 2026-12-03. Milestone 0 and Milestone 1 implemented (2026-12-03); Milestone 2 implemented (2026-12-04); Milestone 3 implemented (2026-12-04); M1 awaited the product owner's review of the points listed under M1.
**Baseline:** [`SPECIFICATION.md`](../../SPECIFICATION.md). This document does not replace it; it records the agreed
implementation plan, decisions taken on open points, findings from current official documentation, and proposed
specification deltas. Where this document and the specification differ, the difference is listed explicitly in
[§4 Specification deltas](#4-proposed-specification-deltas) and must be confirmed before being merged into the specification.

---

## 1. How to use this document (for coding agents)

1. Read `SPECIFICATION.md` in full, then this document.
2. Implement **one milestone at a time** (see §6). For each milestone: summarise scope and acceptance criteria,
   make the smallest runnable change, add tests, update docs, then report completed criteria, files changed,
   checks run, risks and manual steps.
3. Do not treat a Wallet integration as done until it has been tested against the real provider on a real device.
4. Re-check official documentation before implementing provider integrations; facts below were verified on
   2026-12-03 and may change. Items marked **UNCONFIRMED** must be verified before relying on them.

## 2. Development environment

Implementation happens inside **WSL (Ubuntu 26.04)**, with the repository at `~/repos/membiq` (Linux filesystem, not `/mnt/*`).

| Tool | State (verified 2026-12-03) |
| --- | --- |
| Java | 25.0.4 Corretto via sdkman. Only on `PATH` in interactive shells; non-interactive scripts must `source ~/.sdkman/bin/sdkman-init.sh` |
| Node | v26.14.0 LTS at `~/.local/node` (on `PATH` via `~/.profile`). Satisfies Vite 8 (`^20.19.0 \|\| >=22.12.0`) |
| Docker | 29.10.1 with Compose v5.8.1; user in `docker` group |
| Maven | Not installed — use the Maven wrapper (`./mvnw`) |
| Git | 2.53; no remote configured yet |

## 3. Accepted decisions

All recommendations from the planning review were accepted on 2026-12-03.

| # | Topic | Decision |
| --- | --- | --- |
| D1 | Backend stack | Java 25 LTS + Spring Boot **4.2.x** + Maven wrapper. (Boot 4.0.x OSS support ends 2026-12-31; 4.2.x OSS until 2027-12-31.) |
| D2 | Frontend stack | React 19 + TypeScript + Vite 8 + Tailwind CSS 4 |
| D3 | Hosting origin | **Single origin** with `/admin`, `/claim`, `/v` and `/api/v1` routes (simplifies cookies, CSRF and CSP) |
| D4 | Admin authentication | App-managed with Spring Security (no Keycloak in MVP). Server-side session cookie (Secure, HttpOnly, SameSite). Argon2id password hashing with documented parameters. `csrf.spa()` for the SPA |
| D5 | Admin MFA | TOTP implemented in **Milestone 1**, not deferred. A production-profile guard blocks admin access without a completed TOTP factor. Includes enrolment, recovery codes and an audited MFA reset procedure |
| D6 | OIDC readiness | Stable UUID user IDs; email is not the identity key; authentication behind an application service. Document (do not build) an `external_identity (provider, subject, user_id)` table. No OIDC client/provider or SSO in MVP |
| D7 | Import matching | Match rows on `membership_number` only. A shared email is a **warning**, not a rejection, in both import modes |
| D8 | Import default status | Rows without `status` require an explicit administrator confirmation before they are imported as `ACTIVE` |
| D9 | Invitation consumption | Opening the invitation link consumes the single-use token and creates a short-lived **claim session** (~30 min, HttpOnly cookie) that allows adding the card to both wallets and retrying a failed download |
| D10 | Returning members | "Request a new link" flow sent to the stored email; generic response, rate-limited, no account enumeration |
| D11 | QR payload | QR encodes `https://<host>/v#<token>`; the fragment is not sent to the server, logs or referrers; the page POSTs the token to `/api/v1/public/validation`. **Requires a real-device test** that phone cameras preserve the fragment |
| D12 | Static QR replay | Accepted risk: a screenshot of a QR can be replayed (Apple has no rotating barcode). Mitigation: server-side status on every scan + partner visual name check |
| D13 | Validity | `valid_until` is evaluated at validation time; a scheduled job synchronises member status and Wallet state |
| D14 | Rate limiting | In-memory, per-instance limiter for the pilot (no Redis); documented in an ADR with its limits |
| D15 | Wallet credentials | Per-organisation Apple/Google credentials stored in a secret manager, referenced by ID from the database; never in ordinary columns |
| D16 | Wallet account ownership | Each organisation owns its Apple Developer account/Pass Type ID and its Google Wallet issuer. LayerOne acts as service provider |
| D17 | Visual direction | **Approved 2026-12-03.** Own Membiq visual direction (not the Aurum Solutions design system): neutral admin UI, single teal accent `#0B6E69`, organisation colour only on the card and member-facing pages, Space Grotesk headings + Inter body, status always icon + text + colour. Prototype: https://claude.ai/artifact/2PeW3XaHfwSLEbvPhESVWV (private) |
| D18 | Prototype behaviours | Approved with the visual direction: add to both wallets in one visit (D9); partners see full name + masked membership number (e.g. `•••142`); temporary login lockout after 5 failed attempts; MFA recovery codes (D5); distinct invalid states shown to partners (*Associado válido*, *Associação inativa*, *Cartão revogado*, *Cartão inválido*). The organisation may still restrict partner-visible data under spec §4.4 / §23 Q6 |

Screens not yet designed (follow the same direction): Communications, Wallet integrations, Activity/audit, MFA enrolment.

### Still pending confirmation

- Organisation questions in `SPECIFICATION.md` §23 (legal name, Article 9, spreadsheet fields, retention, etc.).
- Email provider, hosting provider, public hostname.
- GitHub remote (none yet).

## 4. Proposed specification deltas

These come from current official documentation or from internal inconsistencies. They are **proposals** until the
product owner confirms them into `SPECIFICATION.md`.

1. **Apple account ownership becomes mandatory** (spec §10.1 says "should"). The Apple DPLA (Attachment 5 §1)
   forbids using your Pass Type ID to sign a third party's pass.
2. **Issuer details on the Apple pass.** DPLA Attachment 5 §2.3: "You agree to state on the Pass the name and
   address, and the contact information (telephone number; email address) to which any end user questions,
   complaints, or claims with respect to Your Pass should be directed." Add organisation address and phone to the
   `Organization` entity and the pass back fields.
3. **Apple device registrations.** Spec §8 lacks an entity for PassKit web-service device registrations
   (device library ID, push token, pass serial). Push tokens are device identifiers: add retention rules.
4. **Pass identity is immutable.** Apple `serialNumber`/`authenticationToken` cannot change; Google objects cannot be
   deleted. Reissue = new pass/object + revoke the old one.
5. **Email uniqueness** (spec §4.2 vs §8.1): see D7.
6. **Claim flow ordering** (spec §4.3 step 9 vs §9.5): see D9.
7. **QR transport** (spec §9.6): see D11.
8. **Article 9 + Google AUP.** If membership reveals special-category data, the organisation name on the pass or
   validation page may itself disclose it, and Google's AUP requires explicit permission for sensitive data
   (see §5.2). Must be resolved before enabling Google Wallet for such an organisation.
9. **MFA lifecycle** (spec §5.2): add enrolment, recovery codes, lost-device reset, and secure provisioning of the
   first `OWNER` account (§4.1).

## 5. Verified provider and platform facts (2026-12-03)

### 5.1 Spring / Java
- Spring Boot 4.2.0 is current; supports Java 17–27. Ships Spring Framework 7.1, Spring Security 7.2,
  Hibernate 7.4, Flyway 12.11 (`spring-boot-starter-flyway` + `org.flywaydb:flyway-database-postgresql` required),
  Testcontainers 2.0.5 (`org.testcontainers.postgresql.PostgreSQLContainer`, `@ServiceConnection` via
  `spring-boot-testcontainers`), Jackson 3 by default, springdoc-openapi 3.2.x.
  Sources: https://spring.io/projects/spring-boot, https://docs.spring.io/spring-boot/system-requirements.html,
  https://docs.spring.io/spring-boot/4.2/appendix/dependency-versions/coordinates.html, https://springdoc.org/
- Java 25 is LTS (GA 2025-09-16). Source: https://openjdk.org/projects/jdk/25/
- Spring Security 7 has built-in MFA (`FactorGrantedAuthority`, `@EnableMultiFactorAuthentication`,
  `requireFactors`) with factors PASSWORD, OTT, WEBAUTHN, X509, AUTHORIZATION_CODE, … — **no TOTP factor**.
  Source: https://docs.spring.io/spring-security/reference/servlet/authentication/mfa.html
  - **CONFIRMED in M1 spike (2026-12-03, Spring Security 7.2.0):** a custom `FACTOR_TOTP` `FactorGrantedAuthority` works with
    `requireFactors`, and `defaultDeniedHandlerForMissingAuthority` can return a JSON 401 to a SPA. See ADR 0002.
- `DelegatingPasswordEncoder` encodes with bcrypt by default; Argon2 needs BouncyCastle (or Password4j encoders).
  Source: https://docs.spring.io/spring-security/reference/features/authentication/password-storage.html
- `csrf.spa()` provides cookie-based CSRF for SPAs (token cookie cleared on login/logout).
  Source: https://docs.spring.io/spring-security/reference/servlet/exploits/csrf.html

### 5.2 Google Wallet
- Use the **Generic** pass ("Membership cards" is a listed example). Source: https://developers.google.com/wallet/generic
  - The same page: cases involving "sensitive information, such as personally identifiable information (PII) and
    health data" may require the **Generic Private** pass (pre-approved use cases only). The boundary is not defined.
    **UNCONFIRMED** whether name + membership number triggers it → check the Generic Private docs and AUP in M4.
  - AUP (effective 2026-10-21): no processing of sensitive data without explicit Google permission.
    Source: https://payments.developers.google.com/terms/aup
- Issuer accounts start in **demo mode** (only Admin/Developer/test users; titles prefixed "[TEST ONLY]").
  Publishing access must be requested after completing the business profile — on the pilot's critical path.
  Source: https://developers.google.com/wallet/generic/test-and-go-live/request-publishing-access
- Service account needs **Developer** access on the issuer; Google Wallet API enabled in Cloud console.
  Source: https://developers.google.com/wallet/generic/getting-started/auth/rest
- Save link: `https://pay.google.com/gp/v/save/<signed_jwt>`; safe JWT length 1800 chars → pre-create
  classes/objects via REST and reference them. Rate limit 20 req/s.
  Sources: https://developers.google.com/wallet/generic/web, https://developers.google.com/wallet/generic/resources/faq
- No delete: revoke by patching `state` to `EXPIRED`. Source: https://developers.google.com/wallet/generic/use-cases/expired-passes
- Messages: `addMessage`; `TEXT_AND_NOTIFY` limited to **3 notifying messages per 24 h**
  (scope per pass/user/issuer **UNCONFIRMED**); max 10 messages per object.
  Source: https://developers.google.com/wallet/generic/use-cases/trigger-push-notifications
- **UNCONFIRMED:** API pricing; update propagation timing to devices; maintenance status of the Java client
  (`google-api-services-walletobjects`). Recommendation: REST + `google-auth-library`, decided in M4.

### 5.3 Apple Wallet
- Requires Apple Developer Program membership (organisation enrolment needs a **D-U-N-S number**; 99 USD/year,
  fee waivers for eligible non-profits). Source: https://developer.apple.com/programs/enroll/
- Pass Type ID certificate chains to **WWDR G4**. Sources:
  https://developer.apple.com/help/account/reference/wwdr-intermediate-certificates, https://www.apple.com/certificateauthority/
- `.pkpass`: `pass.json`, images (icon required), `manifest.json` with **SHA-1** hashes, `signature` = PKCS#7
  detached signature. Use `barcodes` array with `PKBarcodeFormatQR`. Style: `generic` (Apple's example includes
  membership cards); `posterGeneric` (iOS 27) optional with fallback.
  Sources: https://developer.apple.com/documentation/walletpasses/building-a-pass,
  https://developer.apple.com/documentation/walletpasses/pass
- Update web service endpoints under `/v1/devices/...`, `/v1/passes/...`, `/v1/log`; `Authorization: ApplePass <token>`;
  HTTPS in production. Update pushes use the pass certificate and **work only in production**.
  Visible notification only when a field has `changeMessage`; never use it for marketing.
  Source: https://developer.apple.com/documentation/walletpasses/adding-a-web-service-to-update-passes
- No documented sandbox → staging needs its own Pass Type ID in the organisation's account.
- Passes work only on Apple devices.
- **UNCONFIRMED:** certificate validity period; minimum `authenticationToken` length; token-based APNs auth for passes; push rate limits.

## 6. Milestones

Each milestone keeps the application runnable and includes migrations, tests and documentation.

### M0 — Foundation
- README, AGENTS.md, ADRs (D1–D16), `docs/operations/*` skeletons, provider setup checklists.
- `backend/`: Spring Boot 4.2.x, Java 25, Maven wrapper, Flyway V1, Actuator (restricted), health endpoint.
- `frontend/`: Vite + React + TS + Tailwind, lint/typecheck/test scripts.
- `infra/docker/`: Docker Compose with PostgreSQL; `.env.example` with names only.
- GitHub Actions workflow (runs locally-equivalent checks; activates when a remote exists).
- **Acceptance:** backend and frontend start locally; PostgreSQL starts via Compose; Flyway V1 runs; a Testcontainers
  integration test passes; CI definition builds both apps.

### M1 — Organisation, authentication and members
- Login/logout (session), Argon2id, password reset tokens, rate limits, **TOTP MFA with prod guard**, roles,
  organisation settings, member CRUD/search/filter, status transitions, MembershipEvent + AuditEvent.
- **Acceptance:** duplicate membership numbers rejected per organisation; cross-tenant negative tests pass;
  a password-only session is rejected by admin APIs when MFA is required.
- **Status (2026-12-03): implemented.** See [ADR 0009](../architecture/decisions/0009-sessions-lockout-and-first-owner.md) and
  [`docs/operations/admin-accounts-and-mfa.md`](../operations/admin-accounts-and-mfa.md). Beyond the list above it also delivers administrator
  invitations (`POST /admin/users`), audit listing for OWNERs and an operator MFA-reset procedure.
  **Proposals needing confirmation:** membership status transition table incl. reinstating TERMINATED members with a reason (ADR 0009);
  one organisation per user in M1; lockout response reveals account existence after lockout; ADMIN may edit organisation settings (spec §3.1).
  The **Utilizadores** screen (administrator invitations and MFA reset) was delivered at the end of M1.
  **Not in M1:** the frontend screen for the audit trail (API only); real email delivery (M2); automatic `EXPIRED` job (M3).

### M2 — CSV import and invitations
- Template, preview/commit (two modes, D7/D8), row-level errors, invitation tokens (hash only), outbox worker
  with locking/backoff, email adapter (fake in dev), templates, delivery history.
- **Scope moved from M3 (2026-12-04, product owner request):** consumption of the invitation link and the short claim session (D9)
  and the "request a new link" flow (D10) are implemented in M2; the claim page in M2 shows only the card preview and
  an explicit "wallets arrive in a later release" notice. Wallet buttons, passes and QR remain M3+. Decisions: [ADR 0010](../architecture/decisions/0010-csv-import-invitations-and-outbox.md).
- **Acceptance:** 200-row file imported; invalid rows reported; invitation links single-use and expiring; no raw tokens in logs.
- **Status (2026-12-04): implemented.** See [ADR 0010](../architecture/decisions/0010-csv-import-invitations-and-outbox.md) and
  [`docs/operations/imports-and-invitations.md`](../operations/imports-and-invitations.md). **No real email provider yet** (provider not chosen):
  `EmailSender` has the contract, a fake and a disabled implementation. **Proposals needing confirmation:** update mode rejects unmatched rows;
  blank optional cells never clear data; commit needs explicit acknowledgement to skip rejected rows (all-or-nothing for the rest); repeated
  numbers in one file are all rejected; tokens in fragment/body instead of paths (delta to spec §9.5); organisation addressed by public slug in the
  new-link flow; ISO dates only; M1 security emails still bypass the outbox. **Not in M2:** wallet buttons/passes (M3+), SMTP/provider adapter, retention jobs for invitations and outbox.

### M3 — QR validation and pass domain
- Validation credentials (hashed, revocable, rotatable), `/v` page + API (D11), pass lifecycle, revocation/reissue,
  validation events, fake Wallet provider, claim page with claim session (D9).
- **Acceptance:** valid → valid; suspended/terminated/expired → invalid immediately; revoked token → invalid; QR has no personal data.
- **Status (2026-12-04): implemented.** See [ADR 0011](../architecture/decisions/0011-passes-validation-and-expiry-job.md) and
  [`docs/operations/passes-and-validation.md`](../operations/passes-and-validation.md). **Wallets are a fake provider** (`FakeWalletProvider`; `DisabledWalletProvider` in prod): real
  Google/Apple Wallet are M4/M5. Beyond the list above: the 15-minute expiry/sync job (D13), admin card state/history/revoke/reissue, `/v` page, wallet buttons on the claim page.
  **Proposals needing confirmation:** four presentation states with "Cartão expirado" merged into "Associação inativa"; name + masked number only for valid cards; reissue = revoke + new
  invitation (new pass on next claim); how a real Apple pass can be rebuilt on a retry with hash-only tokens (recommend HMAC-derived tokens, decide before M4); no per-organisation switch
  for partner-visible data yet. **Not done:** real-device test that phone cameras keep the `#token` fragment (D11); trusted `X-Forwarded-For` handling (M7); retention of validation events.

### M4 — Google Wallet
- Issuer setup checklist, Generic class/object via REST, save link, update/expire, error mapping.
- **Acceptance:** real Android device adds the pass; QR validation works; revocation verified; messaging only if eligible.

### M5 — Apple Wallet
- Pass generation/signing, download, update web service + device registrations, certificate expiry monitoring.
- **Acceptance:** real iPhone adds the pass; QR validation works; update behaviour verified; renewal runbook documented.

### M6 — Member engagement
- Communication preferences, simple email campaigns (preview, test-send, audience count), Google messages within
  limits, Apple pass updates for legitimate data changes only.

### M7 — Production hardening and pilot
- Security review, retention configuration, backup/restore test, monitoring, deployment, handover.

## 7. Key risks

| Risk | Mitigation |
| --- | --- |
| External approvals (D-U-N-S, Google publishing access) delay the pilot | Start account setup in parallel with M0–M3 |
| Article 9 data / Google AUP blocks Google Wallet | Resolve §23 Q2 before M4 |
| TOTP integration with Spring Security 7 MFA unproven | **Resolved in M1:** spike confirmed, integrated and covered by tests (ADR 0002) |
| Apple update pushes only testable in production | Plan a production-like test with the organisation's account |
| QR fragment behaviour across camera apps | Real-device test in M3 (iOS Camera, Android Camera/Lens) |

## 8. External accounts and credentials needed

- GitHub repository + Actions (remote not configured yet).
- **Apple (organisation-owned):** Developer Program (organisation, D-U-N-S), Pass Type IDs (prod + staging),
  Pass Type ID certificate + private key, WWDR G4; test iPhone.
- **Google (organisation-owned):** Google Pay & Wallet Console issuer, business profile, publishing access;
  Google Cloud project with Wallet API; service account key with Developer access; test accounts; Android device.
- Transactional email provider (EU processing) + SPF/DKIM/DMARC on the sender domain.
- EU hosting, managed PostgreSQL, secret manager/KMS, encrypted backups; DNS/TLS on a `layerone.pt` subdomain.
- Organisation documents: privacy notice, DPA, retention schedule, Article 9 assessment.
