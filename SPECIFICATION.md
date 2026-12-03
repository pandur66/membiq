# LayerOne Membiq

## Product & Technical Implementation Specification

**Document type:** Product requirements + software architecture +
implementation handoff\
**Product:** LayerOne Membiq\
**Publisher/brand:** LayerOne\
**Primary domain:** `layerone.pt`\
**Status:** Baseline specification for the pilot and implementation handoff\
**Language:** European Portuguese for user-facing copy; English for
code, identifiers and technical documentation\
**Intended implementation agents:** OpenAI Codex, Claude Code or
equivalent coding agents

------------------------------------------------------------------------

## Contents

- [1. Purpose and implementation instructions](#1-purpose-and-implementation-instructions)
- [2. Product vision and scope](#2-product-vision-and-scope)
- [3. Users and roles](#3-users-and-roles)
- [4. Core user journeys](#4-core-user-journeys)
- [5. Functional requirements](#5-functional-requirements)
- [6. Architecture](#6-architecture)
- [7. Proposed technology stack](#7-proposed-technology-stack)
- [8. Data model](#8-data-model)
- [9. API design](#9-api-design)
- [10. Apple Wallet integration](#10-apple-wallet-integration)
- [11. Google Wallet integration](#11-google-wallet-integration)
- [12. Security requirements](#12-security-requirements)
- [13. GDPR and privacy requirements](#13-gdpr-and-privacy-requirements)
- [14. Frontend requirements](#14-frontend-requirements)
- [15. Non-functional requirements](#15-non-functional-requirements)
- [16. Testing strategy](#16-testing-strategy)
- [17. CI/CD and development workflow](#17-cicd-and-development-workflow)
- [18. Deployment and operations](#18-deployment-and-operations)
- [19. Commercial and operational model](#19-commercial-and-operational-model)
- [20. Delivery roadmap](#20-delivery-roadmap)
- [21. Definition of Done](#21-definition-of-done)
- [22. Initial acceptance criteria for the pilot](#22-initial-acceptance-criteria-for-the-pilot)
- [23. Open decisions and assumptions](#23-open-decisions-and-assumptions)
- [24. Guidance for Codex / Claude execution](#24-guidance-for-codex-claude-execution)
- [25. Official documentation to consult during implementation](#25-official-documentation-to-consult-during-implementation)
- [26. Product naming and brand usage](#26-product-naming-and-brand-usage)
- [27. Final implementation principle](#27-final-implementation-principle)

## 1. Purpose and implementation instructions

LayerOne Membiq is a web-based membership platform that allows an
association or similar organisation to manage its members, issue digital
membership cards, validate membership through QR codes and communicate
with members.

The initial deployment is for one organisation with up to approximately
200 members. The architecture must be prepared for multiple
organisations (multi-tenancy), because the product may become a
commercial SaaS. Do not build an elaborate enterprise platform before
the pilot proves the workflow.

### 1.1 Instructions for the coding agent

Treat this document as the product and architecture baseline.

Before implementing:

1.  Inspect the repository and report its current state.
2.  Identify missing decisions, external credentials and infrastructure
    dependencies.
3.  Propose a short implementation plan divided into independently
    testable milestones.
4.  Create or update `README.md`, `AGENTS.md` (or equivalent agent
    instructions), architecture decision records and the issue/task
    breakdown.
5.  Do not silently change the requirements in this document. Record
    proposed changes as decisions.
6.  Implement in small vertical slices. Keep the application runnable
    after every milestone.
7.  Do not fake successful Apple/Google Wallet integration. Use provider
    interfaces and explicit sandbox/test implementations until real
    credentials and issuer accounts are configured.
8.  Never commit secrets, private keys, certificates, production member
    data or `.env` files.
9.  Add automated tests with each feature. Do not defer all testing
    until the end.
10. At the end of each milestone, report files changed, tests executed,
    outstanding risks and manual steps required.

If a provider API detail, SDK behaviour, pricing, quota or policy may
have changed, consult the current official documentation before
implementation. Do not infer behaviour from old examples or blog posts.

### 1.2 Requirement priorities

-   **MUST:** Required for the initial production pilot.
-   **SHOULD:** Strongly recommended; implement unless there is a
    documented reason not to.
-   **COULD:** Useful extension, not a blocker for the pilot.
-   **LATER:** Explicitly outside the initial implementation.

------------------------------------------------------------------------

## 2. Product vision and scope

### 2.1 Problem

The organisation currently maintains a spreadsheet of members and a
simple web page listing partner businesses and their discounts. It needs
a low-friction way to issue digital membership cards and let partner
businesses check whether someone is a valid member.

### 2.2 Product goals

1.  Replace manual membership-card handling with digital cards.
2.  Let members add their card to Apple Wallet or Google Wallet without
    installing a dedicated mobile app.
3.  Allow partner businesses to validate membership by scanning a QR
    code with an ordinary phone camera.
4.  Let administrators import and manage members without technical
    assistance.
5.  Support member communications, including email and Wallet-related
    updates/messages where the provider supports them.
6.  Keep personal data exposure to a minimum and support GDPR
    obligations.
7.  Establish a reusable SaaS foundation for more than one organisation.

### 2.3 Non-goals for the first release

Do not implement these unless separately approved:

-   Native iOS or Android application.
-   Full accounting, invoicing, payments or membership-fee collection.
-   Partner portal with partner accounts and complex permissions.
-   Discount catalogue or partner directory. The organisation already
    has a website for this.
-   Automatic synchronisation with an external membership database.
-   Complex CRM, marketing automation or visual campaign builder.
-   Microservices, Kubernetes or event-streaming infrastructure.
-   Public self-registration that creates a membership without
    administrator approval.
-   A general-purpose identity provider.
-   Offline QR validation. Validation must check current server-side
    membership status.
-   Automatic import from arbitrary spreadsheet formats. Support a
    documented CSV template first.

------------------------------------------------------------------------

## 3. Users and roles

### 3.1 Organisation administrator

Can: - Sign in to the administration area. - Manage organisation profile
and branding. - Import, create, view, edit, activate and deactivate
members. - Issue or resend card invitations. - Revoke or reissue a
digital card. - View validation history and communication delivery
status. - Send permitted communications to members. - Manage
administrator accounts and settings, subject to role permissions.

### 3.2 Member

Can: - Receive an invitation at the email address held by the
organisation. - Open a secure, time-limited invitation link. - View
their card and add it to Apple Wallet or Google Wallet. - Access the
card again through a secure link, subject to the chosen authentication
design. - Receive relevant administrative communications and, where
enabled, Wallet updates/messages. - Request correction of inaccurate
personal information through the organisation.

A member does not need to create a password or install a Membiq app for
the initial card-claim flow.

### 3.3 Partner staff

For the initial release, partner staff do not need an account.

Can: - Scan the QR code using the phone camera. - Open a public
validation page. - See the minimum information required to confirm
membership validity.

The validation page must not expose member email, phone number, address,
date of birth or other unnecessary information.

### 3.4 Platform operator

A future internal LayerOne role may support SaaS operations across
organisations. Do not create broad platform-operator access in the pilot
unless needed. If implemented, it must be separate from organisation
administrator permissions and fully audited.

------------------------------------------------------------------------

## 4. Core user journeys

### 4.1 Organisation onboarding

1.  An organisation is created in the platform.
2.  An organisation administrator account is provisioned securely.
3.  The administrator configures name, logo, colours, contact details
    and public URLs.
4.  The organisation supplies its Apple Developer and Google Wallet
    issuer credentials/accounts when those integrations are enabled.
5.  The administrator imports the member list from the documented CSV
    template.
6.  The system reports imported, rejected and duplicate rows, with
    actionable error messages.

### 4.2 Member import

1.  Administrator downloads the CSV template.
2.  Administrator uploads a CSV file.
3.  The system validates headers, required fields, email format,
    duplicate identifiers and data lengths.
4.  The system shows a preview before committing.
5.  Administrator confirms the import.
6.  Each accepted row creates or updates a member according to an
    explicit import mode.
7.  The system records an import summary and audit event.

Do not silently overwrite existing records. Provide at least two
explicit modes: - **Create only:** reject rows whose membership number
or email already exists in the organisation. - **Update matching:**
update existing records using the configured stable membership
identifier; show a preview of changes.

CSV requirements: - UTF-8, with optional BOM support. - Comma delimiter
by default; allow semicolon if detected or explicitly selected. -
Documented column names. - Trim whitespace. - Preserve leading zeros in
membership numbers. - Treat membership numbers as strings, not
integers. - Reject malformed rows with row number and reason. - Set a
configurable maximum file size and row count.

Suggested initial columns:

| Column | Required | Notes |
| --- | --- | --- |
| `membership_number` | Yes | Unique within organisation; string |
| `first_name` | Yes | |
| `last_name` | Yes | |
| `email` | Yes | Used for invitations |
| `status` | No | Defaults to `ACTIVE` if omitted only when administrator confirms |
| `valid_until` | No | Optional date |
| `external_reference` | No | Optional source-system reference |

Do not import sensitive or unnecessary fields.

### 4.3 Member invitation and card claim

1.  Administrator selects one or more eligible members and requests
    invitations.
2.  The system generates a cryptographically secure, random,
    single-purpose token.
3.  Only a hash of the token is stored in the database.
4.  The system emails a link to the address already stored for that
    member.
5.  The link expires after a configurable period (default: 72 hours) and
    is single-use.
6.  The member opens the link and sees a minimal card preview.
7.  The member chooses Apple Wallet or Google Wallet.
8.  The platform creates or retrieves the corresponding pass/object and
    returns the provider-supported add-to-wallet link/file.
9.  The invitation token is consumed. The member may request a new link
    through a safe flow.

The request flow must not reveal whether an email address or membership
number exists. Use generic responses and rate limiting.

### 4.4 Card validation

1.  A QR code is displayed on the digital card.
2.  The QR contains an opaque, random validation token or URL. It must
    not contain the member's email, name, membership number or other
    personal data.
3.  Partner staff scan the QR using the phone camera.
4.  A public HTTPS page calls the backend to validate the token.
5.  The backend checks the token, organisation and current membership
    status.
6.  The page displays a clear valid/invalid result and only the minimum
    permitted member information.

Suggested valid response: - Status: **Associado válido** - Member name
(only if the organisation determines this is necessary for visual
identity checking) - Membership number (consider displaying only a
masked or shortened form) - Validity date, if relevant - Timestamp of
this check

Suggested invalid responses: - **Cartão inválido** - **Associação
inativa** - **Cartão revogado** - **Cartão expirado**

Do not reveal the reason for invalidity if doing so would disclose
unnecessary personal information. The organisation must decide what
partner staff are authorised to see.

The partner should compare the displayed name/photo (if a photo is ever
introduced) with the person presenting the card. Do not add a member
photo in the MVP.

### 4.5 Member status changes

When a membership is suspended, expired or terminated: - The backend
must immediately reject future validation requests. - The administrator
can revoke the associated digital pass. - The platform should request a
Wallet pass update where supported. - The QR token must be invalidated
if the card is reissued or revoked. - Historical validation records
remain subject to the retention policy.

Wallet content is a cached representation. It is never the source of
truth for membership validity.

### 4.6 Communications

Email remains the primary reliable communication channel.

The architecture must support: - Administrative email (invitation, card
reissue, account/security notices). - Member communications
(announcements and relevant updates). - Future campaigns with audience
selection and delivery history. - Google Wallet messages where supported
by the current API and issuer configuration. - Apple Wallet pass updates
where supported.

Important provider distinction: - Google Wallet supports message
functionality associated with passes, with notification behaviour
subject to current API rules, quotas and eligibility. - Apple Wallet
pass updates are not equivalent to unrestricted marketing push
notifications. Updating a pass may cause the device to receive an update
notification, but the platform must not promise arbitrary promotional
push delivery.

Before implementing notification features, verify current official Apple
and Google documentation, restrictions, quotas, consent requirements and
approval status.

Do not send marketing communications merely because someone claimed a
membership card. Store communication preferences and the legal
basis/purpose for each communication category.

------------------------------------------------------------------------

## 5. Functional requirements

### 5.1 Organisation and branding

-   **MUST** Store organisation name, legal name (if needed), logo,
    primary colour, contact email and public website URL.
-   **MUST** Scope all organisation data by `organization_id`.
-   **SHOULD** Allow basic card branding configuration.
-   **MUST** Validate image type and size; process images safely.
-   **MUST** Avoid exposing internal storage paths.

### 5.2 Authentication and administration

-   **MUST** Provide secure administrator login.
-   **MUST** Use secure password hashing (Argon2id preferred, or a
    maintained framework default with documented parameters).
-   **MUST** Support password reset using short-lived, single-use
    tokens.
- **MUST** Enable administrator MFA before production. TOTP is the initial recommended method; document any alternative in an ADR.
-   **MUST** Apply session expiration and secure cookie settings.
-   **MUST** Protect all admin endpoints with server-side authorization.
-   **MUST** Add rate limits to login and password-reset endpoints.
-   **MUST** Audit security-sensitive actions.
-   **MUST** Never rely on frontend-only permission checks.

### 5.3 Member management

-   **MUST** List, search and filter members.
-   **MUST** View member details.
-   **MUST** Create and edit a member.
-   **MUST** Activate, suspend and terminate membership.
-   **MUST** Track membership status and optional validity dates.
-   **MUST** Prevent duplicate membership numbers within the same
    organisation.
-   **SHOULD** Support bulk actions for invitations and status changes.
-   **MUST** Record who changed status and when.

Suggested statuses: - `ACTIVE` - `SUSPENDED` - `EXPIRED` - `TERMINATED`

Do not conflate the member's existence with the current membership
status. A person may remain in the database after membership
termination, subject to retention rules.

### 5.4 Digital passes

-   **MUST** Generate Apple Wallet passes.
-   **MUST** Generate Google Wallet passes.
-   **MUST** Include organisation branding, member name and membership
    number.
-   **MUST** Include an opaque QR validation URL/token.
-   **MUST** Support pass revocation and reissue.
-   **MUST** Keep the backend as the source of truth.
-   **SHOULD** Support card expiry.
-   **SHOULD** Update a pass when relevant member or organisation
    details change.
-   **MUST** Store provider identifiers and lifecycle state, not private
    keys or raw credentials in ordinary database columns.

Suggested pass fields: - Organisation display name - Card label
(e.g. "Cartão de Associado") - Member full name - Membership number -
Optional validity date - QR code - Link to the organisation's existing
partner/discount page - Support/contact URL or email

Do not put email, phone, address or sensitive membership categories on
the pass.

### 5.5 Validation

-   **MUST** Be accessible from mobile browsers without login or app
    installation.
-   **MUST** Use HTTPS.
-   **MUST** Validate current membership status server-side on every
    scan.
-   **MUST** Use high-entropy random tokens; no sequential IDs.
-   **MUST** Support token revocation and rotation.
-   **MUST** Rate-limit validation requests.
-   **MUST** Avoid search or enumeration endpoints.
-   **SHOULD** Record validation timestamp, outcome, organisation and
    token/pass reference.
-   **SHOULD** Avoid storing partner staff IP addresses unless justified
    and covered by retention/privacy policy.
-   **MUST** Provide accessible, readable valid/invalid states on small
    screens.

### 5.6 Email

-   **MUST** Use a transactional email provider or SMTP relay.
-   **MUST** Use verified sender domain configuration (SPF, DKIM and
    DMARC).
-   **MUST** Provide templates for invitations, reissue and
    administrative notices.
-   **MUST** Record delivery attempts and provider message IDs where
    available.
-   **MUST** Handle provider failures and retries safely.
-   **MUST** Avoid duplicate sends caused by retries.
-   **SHOULD** Support organisation-specific sender display name and
    reply-to, subject to domain verification.
-   **MUST** Avoid logging full invitation URLs or tokens.

### 5.7 Communications module

Build the data model and provider interfaces so the feature can evolve,
but keep the first campaign interface simple.

-   **MUST** Distinguish transactional/administrative messages from
    optional promotional communications.
-   **MUST** Store communication preferences and their
    timestamps/source.
-   **MUST** Record campaign purpose, audience, channel, status and
    delivery result.
-   **SHOULD** Allow an administrator to send an announcement to all
    eligible members.
-   **SHOULD** Support a test-send/preview before dispatch.
-   **SHOULD** Support scheduled sending only after reliable queue
    processing exists.
-   **MUST** Respect unsubscribe/opt-out where applicable.
-   **MUST** Apply provider limits and prevent accidental repeated
    notification sends.

Initial channels: 1. Email. 2. Google Wallet message, if the
organisation's issuer is eligible and current API rules allow it. 3.
Apple Wallet pass update, only for legitimate pass data/state updates.

### 5.8 Audit and reporting

-   **MUST** Record administrator actions for imports, status changes,
    invitations, revocations and communications.
-   **SHOULD** Provide a basic dashboard: total members, active members,
    cards issued by platform, invitations pending and recent validation
    outcomes.
-   **MUST** Limit audit data to what is needed.
-   **MUST** Define retention and deletion policies.

------------------------------------------------------------------------

## 6. Architecture

### 6.1 Architectural style

A layered modular monolith:

-   **Presentation:** REST controllers and frontend.
-   **Application:** use cases, orchestration, authorization checks and
    transaction boundaries.
-   **Domain:** entities, value objects, domain rules and interfaces.
-   **Infrastructure:** JPA repositories, email provider, Apple/Google
    adapters, storage and external API clients.

Keep provider-specific code behind interfaces. Domain logic must not
depend directly on Apple or Google SDK classes.

### 6.2 High-level components

``` text
Browser
  |
  +-- Administration UI (React)
  |       |
  |       +-- Admin REST API
  |
  +-- Member card-claim page
  |       |
  |       +-- Claim API
  |
  +-- Public QR validation page
          |
          +-- Validation API

Spring Boot application
  |
  +-- Identity & Access
  +-- Organization & Branding
  +-- Member & Membership
  +-- Import
  +-- Pass Orchestration
  |     +-- Apple Wallet adapter
  |     +-- Google Wallet adapter
  +-- Verification
  +-- Communication
  |     +-- Email adapter
  |     +-- Google Wallet messaging adapter
  |     +-- Apple pass update adapter
  +-- Audit
  |
  +-- PostgreSQL
  +-- Email provider
  +-- Apple Wallet services
  +-- Google Wallet API
```

### 6.3 Authentication and identity management

For the MVP, administrator authentication is managed by the application using Spring Security. Do not deploy or integrate Keycloak in the MVP. This is a scope and operational simplicity decision, not a rejection of Keycloak for a later stage.

Requirements:

- Store administrator credentials in the application database using secure password hashing; never store or log plaintext passwords.
- Use short-lived, single-use password-reset tokens and secure session or token handling as specified by the implementation ADR.
- Enable administrator MFA before production; TOTP is the initial recommended method.
- Keep authentication concerns behind application services and Spring Security configuration so an external identity provider can be introduced later.
- Preserve stable internal user identifiers and map external identities to those identifiers; do not make email the identity key.
- Prepare for future OpenID Connect (OIDC) integration through standard OIDC concepts and documented provider boundaries. Do not implement an OIDC provider/client or SSO flow in the MVP unless separately approved.
- Reassess Keycloak or another OIDC provider when SSO, federation, centralized identity lifecycle, or a larger administrator population justifies its additional operational cost.

### 6.4 Authorization and organisation access

Authentication establishes who the administrator is; authorization determines what that administrator may do and which organisation's data they may access. Keep these checks separate. Enforce roles and organisation membership server-side on every protected operation. The organisation context must come from the authenticated user's membership, never from an untrusted request parameter alone. Partner QR validation remains a deliberately limited public flow and must expose only the approved minimum data.

### 6.5 Multi-tenancy

Use shared database and shared schema with `organization_id` on every
tenant-owned table.

Requirements: - Resolve organisation context from the authenticated
user's organisation membership, not from an untrusted request parameter
alone. - Every tenant-scoped repository query must include organisation
scope. - Enforce unique constraints with `organization_id`. - Add tests
proving that one organisation cannot access another organisation's
members, passes, campaigns or audit data. - Public validation tokens
must resolve to exactly one organisation and pass. - Do not use a
client-supplied `organization_id` as authorization. - Consider
PostgreSQL Row-Level Security as an additional defence, not a
replacement for application authorization. Do not introduce it without
tests and a clear transaction-context strategy.

### 6.6 Background work

Email dispatch, bulk invitations, pass updates and campaigns should not
block HTTP requests.

For the pilot, a PostgreSQL-backed job/outbox table and a scheduled
worker may be sufficient. Use reliable locking/claiming so multiple
application instances cannot process the same job concurrently.

Requirements: - At-least-once processing with idempotent handlers. -
Retry transient failures with bounded exponential backoff. - Permanent
failure state and administrator visibility. - Dead-letter/failed job
visibility. - Avoid duplicate campaign delivery. - Do not add Redis or a
message broker unless actual scale or operational needs justify it.

### 6.7 Idempotency

Use idempotency keys or deterministic job references for: - Invitation
dispatch. - Pass creation and reissue. - Provider update requests. -
Campaign delivery.

Repeated requests must not create duplicate active cards or send
duplicate emails unintentionally.

------------------------------------------------------------------------

## 7. Proposed technology stack

Use a modular monolith. Do not introduce microservices for this product.

### 7.1 Backend

-   Java 25 if supported by the selected stable Spring Boot release and
    hosting environment; otherwise use the latest supported Java LTS
    version.
-   Spring Boot (current stable release at implementation time).
-   Spring Web.
-   Spring Security.
-   Spring Data JPA.
-   Bean Validation.
-   PostgreSQL.
-   Flyway migrations.
-   Actuator with restricted exposure.
-   JUnit 5 / current supported JUnit version.
-   Testcontainers for PostgreSQL integration tests.
-   OpenAPI documentation.

The coding agent must verify the compatibility matrix for Java, Spring
Boot and libraries before selecting exact versions. Pin versions and use
dependency updates deliberately.

### 7.2 Frontend

-   React.
-   TypeScript.
-   Vite.
-   Tailwind CSS.
-   A maintained component/accessibility library where useful.
-   React Router or an equivalent lightweight routing solution.
-   A generated or manually maintained API client based on the OpenAPI
    contract.

Use responsive layouts. The administration area is primarily
desktop/tablet; card claim and QR validation are mobile-first.

### 7.3 Infrastructure

-   European hosting provider or region, selected after reviewing data
    processing terms, backups, subprocessors, security and data
    location.
-   PostgreSQL managed service or securely operated PostgreSQL instance.
-   HTTPS via managed certificates/reverse proxy.
-   Object storage for organisation logos and generated artefacts only
    if needed.
-   Transactional email provider.
-   GitHub Actions for CI/CD.
-   Separate development, staging and production environments.

A European hosting location alone does not make the service
GDPR-compliant.

### 7.4 Suggested repository structure

A monorepo is sufficient:

``` text
membiq/
  AGENTS.md
  README.md
  SPECIFICATION.md
  docs/
    architecture/
      decisions/
    operations/
      deployment.md
      backups-and-restore.md
      incident-response.md
      privacy-and-retention.md
  backend/
    src/main/java/pt/layerone/membiq/
      organization/
      identity/
      member/
      membership/
      pass/
        application/
        domain/
        infrastructure/
        apple/
        google/
      verification/
      communication/
        email/
        campaigns/
        wallet/
      audit/
      shared/
    src/main/resources/
      db/migration/
      application.yml
  frontend/
    src/
      app/
      features/
        auth/
        dashboard/
        organizations/
        members/
        imports/
        passes/
        communications/
        settings/
      components/
      lib/
  infra/
    docker/
    deployment/
  .github/
    workflows/
```

The exact package structure may be adjusted, but keep business modules
separated and avoid a single generic `service` package containing the
whole application.

------------------------------------------------------------------------

## 8. Data model

Use UUIDs for internal primary keys. Use timestamps in UTC. Use
`timestamptz` in PostgreSQL. Use explicit enums or constrained strings
with migrations.

### 8.1 Entities

#### `Organization`

-   `id`
-   `name`
-   `legal_name` nullable
-   `slug` unique
-   `logo_asset_id` nullable
-   `primary_color`
-   `contact_email`
-   `website_url`
-   `partner_directory_url` nullable
-   `timezone` (default Europe/Lisbon for the pilot, configurable)
-   `status`
-   `created_at`
-   `updated_at`

#### `User`

-   `id`
-   `email`
-   `password_hash`
-   `display_name`
-   `status`
-   `mfa_enabled`
-   `created_at`
-   `updated_at`
-   `last_login_at`

#### `OrganizationUser`

-   `id`
-   `organization_id`
-   `user_id`
-   `role` (`OWNER`, `ADMIN`, possibly `VIEWER` later)
-   `created_at`

Unique constraint: `(organization_id, user_id)`.

#### `Member`

-   `id`
-   `organization_id`
-   `membership_number` (string)
-   `first_name`
-   `last_name`
-   `email`
-   `status`
-   `valid_from` nullable
-   `valid_until` nullable
-   `external_reference` nullable
-   `created_at`
-   `updated_at`
-   `created_by`
-   `updated_by`

Unique constraint: `(organization_id, membership_number)`. Consider
whether email must be unique; do not assume it, because family/shared
email addresses may exist.

#### `MembershipEvent`

-   `id`
-   `organization_id`
-   `member_id`
-   `event_type`
-   `previous_status`
-   `new_status`
-   `reason` nullable
-   `performed_by`
-   `created_at`

#### `DigitalPass`

-   `id`
-   `organization_id`
-   `member_id`
-   `provider` (`APPLE`, `GOOGLE`)
-   `provider_pass_id` or equivalent provider object identifier
-   `status` (`PENDING`, `ACTIVE`, `REVOKED`, `EXPIRED`, `ERROR`)
-   `serial_number` or provider-specific stable identifier
-   `issued_at`
-   `updated_at`
-   `revoked_at` nullable
-   `last_provider_sync_at` nullable
-   `provider_error_code` nullable

Do not store private keys, signing certificates or service-account
private keys in this table.

#### `ValidationCredential`

-   `id`
-   `organization_id`
-   `digital_pass_id`
-   `token_hash`
-   `status` (`ACTIVE`, `REVOKED`, `EXPIRED`)
-   `created_at`
-   `expires_at` nullable
-   `revoked_at` nullable
-   `last_used_at` nullable

Store only a cryptographic hash of the raw random token. Use a
high-entropy token generated by a cryptographically secure random number
generator. Compare hashes safely.

#### `ValidationEvent`

-   `id`
-   `organization_id`
-   `digital_pass_id`
-   `validation_credential_id`
-   `result`
-   `created_at`
-   `client_context` only if justified and minimised

Do not store raw QR tokens.

#### `Invitation`

-   `id`
-   `organization_id`
-   `member_id`
-   `token_hash`
-   `status` (`PENDING`, `CONSUMED`, `EXPIRED`, `REVOKED`)
-   `expires_at`
-   `created_at`
-   `consumed_at` nullable
-   `created_by`

#### `CommunicationPreference`

-   `id`
-   `organization_id`
-   `member_id`
-   `purpose` (e.g. `ADMINISTRATIVE`, `MARKETING`)
-   `channel` (`EMAIL`, `GOOGLE_WALLET`, `APPLE_WALLET_UPDATE`)
-   `enabled`
-   `captured_at`
-   `capture_source`
-   `legal_basis_reference` nullable

Do not treat all communications as marketing. Have the organisation
validate legal basis and preference semantics.

#### `Campaign`

-   `id`
-   `organization_id`
-   `name`
-   `purpose`
-   `channel`
-   `content_reference` or template/content fields
-   `status` (`DRAFT`, `SCHEDULED`, `PROCESSING`, `COMPLETED`,
    `CANCELLED`, `FAILED`)
-   `created_by`
-   `created_at`
-   `scheduled_at` nullable
-   `started_at` nullable
-   `completed_at` nullable

#### `CampaignDelivery`

-   `id`
-   `organization_id`
-   `campaign_id`
-   `member_id`
-   `channel`
-   `status`
-   `provider_message_id` nullable
-   `attempt_count`
-   `last_error_code` nullable
-   `created_at`
-   `sent_at` nullable

Unique constraint should prevent duplicate delivery for the same
campaign/member/channel unless an explicit retry/reissue policy applies.

#### `ImportJob`

-   `id`
-   `organization_id`
-   `created_by`
-   `filename`
-   `mode`
-   `status`
-   `total_rows`
-   `accepted_rows`
-   `rejected_rows`
-   `result_summary`
-   `created_at`
-   `completed_at`

Avoid retaining the uploaded file longer than required. Prefer
processing in memory/temporary storage with strict size limits, or
delete the file after processing.

#### `AuditEvent`

-   `id`
-   `organization_id`
-   `actor_user_id` nullable
-   `action`
-   `entity_type`
-   `entity_id`
-   `metadata` (allowlisted, minimised JSON)
-   `created_at`

Never put passwords, raw tokens, complete email content, private
credentials or unnecessary personal data in audit metadata.

#### `OutboxJob`

-   `id`
-   `organization_id`
-   `job_type`
-   `deduplication_key`
-   `payload` (minimal reference data; avoid unnecessary PII)
-   `status`
-   `attempt_count`
-   `available_at`
-   `locked_at` nullable
-   `completed_at` nullable
-   `last_error_code` nullable
-   `created_at`

### 8.2 Data retention

Implement configurable retention policies and document defaults before
production.

Suggested starting points to validate with the organisation: - Expired
invitation token records: retain minimal metadata for a short
operational period, then delete/anonymise. - Validation events: retain
only for an agreed operational/security period. - Campaign delivery
logs: retain only as long as needed for proof of delivery and support. -
Terminated member records: retain or delete according to the
organisation's legal obligations and retention schedule. - Audit events:
retain according to a documented security/accountability policy.

Do not choose retention periods solely for convenience. The
organisation, as controller, must approve them.

------------------------------------------------------------------------

## 9. API design

Use `/api/v1` for versioned APIs. Return consistent error structures.
Use Bean Validation. Generate OpenAPI documentation.

### 9.1 Authentication

-   `POST /api/v1/auth/login`
-   `POST /api/v1/auth/logout`
-   `POST /api/v1/auth/password/forgot`
-   `POST /api/v1/auth/password/reset`
-   `POST /api/v1/auth/mfa/challenge` (if MFA enabled)

Use secure, HttpOnly, SameSite cookies for browser sessions where
appropriate. Avoid storing long-lived access tokens in localStorage.

### 9.2 Organisation

-   `GET /api/v1/admin/organization`
-   `PATCH /api/v1/admin/organization`
-   `GET /api/v1/admin/organization/wallet-status`

### 9.3 Members

-   `GET /api/v1/admin/members`
-   `POST /api/v1/admin/members`
-   `GET /api/v1/admin/members/{memberId}`
-   `PATCH /api/v1/admin/members/{memberId}`
-   `POST /api/v1/admin/members/{memberId}/activate`
-   `POST /api/v1/admin/members/{memberId}/suspend`
-   `POST /api/v1/admin/members/{memberId}/terminate`
-   `POST /api/v1/admin/members/{memberId}/invite`
-   `POST /api/v1/admin/members/{memberId}/passes/reissue`

Support pagination, filtering and sorting. Never accept a member ID
without enforcing organisation ownership.

### 9.4 Import

-   `GET /api/v1/admin/imports/template`
-   `POST /api/v1/admin/imports/preview`
-   `POST /api/v1/admin/imports/commit`
-   `GET /api/v1/admin/imports/{importId}`

The preview should return row-level validation results. Commit should
require a reference to the preview/import job and a confirmation step.

### 9.5 Member claim

-   `GET /claim/{token}` (web page or frontend route)
-   `POST /api/v1/public/claims/{token}/consume`
-   `POST /api/v1/public/claims/{token}/wallet-link`

Do not put tokens in application logs, analytics or error reporting.
Consider URL referrer leakage: set a strict `Referrer-Policy` and avoid
third-party assets on token-bearing pages.

### 9.6 Validation

-   `GET /v/{token}` (mobile page)
-   `POST /api/v1/public/validation/{token}`

Prefer POST for validation if it reduces accidental token leakage in
logs/history, while the QR may open a page route that submits the token
in a request body. If a GET route is required for usability, explicitly
mitigate logging, caching and referrer leakage.

Response should contain only: - `valid` - `display_status` -
`member_display_name` if authorised - `membership_number_display`
(masked or limited, if needed) - `valid_until` if relevant -
`checked_at`

Use `Cache-Control: no-store`.

### 9.7 Communications

-   `GET /api/v1/admin/campaigns`
-   `POST /api/v1/admin/campaigns`
-   `GET /api/v1/admin/campaigns/{campaignId}`
-   `POST /api/v1/admin/campaigns/{campaignId}/preview`
-   `POST /api/v1/admin/campaigns/{campaignId}/test-send`
-   `POST /api/v1/admin/campaigns/{campaignId}/dispatch`
-   `GET /api/v1/admin/campaigns/{campaignId}/deliveries`
-   `GET /api/v1/admin/members/{memberId}/communication-preferences`
-   `PATCH /api/v1/admin/members/{memberId}/communication-preferences`

Ensure dispatch endpoints are permission-protected, idempotent and
subject to confirmation.

### 9.8 API error format

Use a consistent structure, for example:

``` json
{
  "type": "https://layerone.pt/problems/validation-error",
  "title": "Validation failed",
  "status": 400,
  "detail": "One or more fields are invalid.",
  "instance": "/api/v1/admin/members",
  "code": "VALIDATION_ERROR",
  "fieldErrors": [
    {
      "field": "email",
      "code": "INVALID_FORMAT",
      "message": "Enter a valid email address."
    }
  ]
}
```

Do not return stack traces, SQL errors, provider credentials or internal
implementation details.

------------------------------------------------------------------------

## 10. Apple Wallet integration

### 10.1 Requirements

Apple Wallet passes are `.pkpass` packages signed with an Apple-issued
Pass Type ID certificate.

The organisation should own: - Apple Developer Program membership. -
Pass Type ID. - Signing certificate and private key. - Relevant
identifiers and configuration.

LayerOne may operate the integration as a processor/service provider,
but credentials must be provisioned and controlled under an agreed
secure arrangement. Do not make the developer's personal Apple account
the permanent owner of the organisation's passes.

### 10.2 Implementation

Create an interface such as:

``` java
public interface AppleWalletProvider {
    WalletPassResult createOrUpdatePass(PassRequest request);
    WalletPassResult revokePass(PassReference reference);
    WalletPassDownload getDownload(PassReference reference);
}
```

The actual method contract may be refined to match Apple requirements.

Implement: - Pass generation. - Manifest creation. - Cryptographic
signing. - Correct pass fields and QR barcode. - Secure download
response. - Pass update web service endpoints if remote updates are in
scope. - Device registration/update handling where required by Apple's
protocol. - Certificate expiry monitoring and operational documentation.

### 10.3 Important constraints

-   Verify current Apple Wallet Pass documentation and certificate
    requirements.
-   Confirm pass type design and supported fields.
-   Confirm current rules for updates, web service authentication and
    notifications.
-   Do not describe Apple pass updates as general-purpose promotional
    push notifications.
-   Do not claim that a pass update will always produce a visible
    notification.
-   Never store private keys in source control or plain application
    configuration.
-   Use encrypted secret storage and document key rotation/revocation.
-   Include a staging/test Pass Type ID strategy if available and
    appropriate.

------------------------------------------------------------------------

## 11. Google Wallet integration

### 11.1 Requirements

Use the Google Wallet API and an appropriate pass type, likely Generic
Pass, subject to validation of current product requirements.

The organisation should own: - Google Wallet issuer account. - Google
Cloud project/API configuration, as applicable. - Service account
identity and permissions. - Issuer approval and publishing status.

Do not make LayerOne's own issuer the permanent issuer for unrelated
customer organisations unless a deliberate platform-level issuer model
is later designed and approved.

### 11.2 Implementation

Create an interface such as:

``` java
public interface GoogleWalletProvider {
    WalletPassResult createOrUpdatePass(PassRequest request);
    WalletPassResult revokePass(PassReference reference);
    String createAddToWalletUrl(PassReference reference);
    WalletMessageResult sendMessage(WalletMessageRequest request);
}
```

Implement: - Generic Class/Object or the currently recommended pass
model. - Issuer/object identifiers. - Signed Add to Google Wallet URL. -
Object update and lifecycle management. - QR barcode payload. - Message
support, if enabled for the issuer and allowed by current policy. -
Error mapping and retry strategy.

### 11.3 Important constraints

-   Verify current API, issuer approval, account setup, permissions,
    quotas and message restrictions.
-   Do not assume there is no cost in every possible usage model; verify
    current commercial terms.
-   Do not hard-code quotas from old documentation.
-   Do not put service-account private keys in source control or
    ordinary database fields.
-   Provide a setup checklist for the organisation.

------------------------------------------------------------------------

## 12. Security requirements

Security is a release requirement, not a later enhancement.

### 12.1 Application security

-   HTTPS only in production.
-   Secure headers, including Content Security Policy appropriate to the
    frontend.
-   CSRF protection when cookie-based authentication is used.
-   CORS restricted to known application origins.
-   Server-side authorization on every admin operation.
-   Input validation and output encoding.
-   Parameterised database access through JPA or safe query mechanisms.
-   Rate limits for login, reset, invitation and public validation.
-   Secure session cookies.
-   No secrets in logs.
-   Dependency and container vulnerability scanning in CI.
-   Regular dependency updates.
-   Production error pages must not expose internals.

### 12.2 Tokens and cryptography

-   Generate tokens using a cryptographically secure random source.
-   Use sufficient entropy (at least 128 bits; 256 bits preferred).
-   Store token hashes, not raw tokens.
-   Use separate token purposes and scopes.
-   Make invitation tokens single-use and time-limited.
-   Make validation credentials revocable and rotatable.
-   Use constant-time comparison where applicable.
-   Use modern TLS.
-   Use managed KMS/secret manager or encrypted secret storage for
    provider credentials.

### 12.3 Tenant isolation

-   Enforce tenant scope in service/repository layer.
-   Add negative integration tests across tenants.
-   Never rely on opaque UUIDs as the only access-control mechanism.
-   Avoid cross-tenant information in logs, errors and metrics.

### 12.4 Operational security

-   Administrator MFA must be enabled before production; TOTP is the initial recommended method.
-   Least privilege for database, cloud, email and Wallet credentials.
-   Separate staging and production credentials.
-   Encrypted backups.
-   Tested restore procedure.
-   Security incident process and contact.
-   Audit administrator and credential-management actions.

------------------------------------------------------------------------

## 13. GDPR and privacy requirements

This section is an engineering baseline, not legal advice. The
organisation will normally be the data controller. LayerOne may act as
processor when processing personal data on the organisation's
instructions. The actual roles and obligations must be confirmed
contractually.

### 13.1 Data minimisation

Collect only what is required: - Name. - Membership number. - Email. -
Membership status. - Optional validity date. - Technical pass and audit
references.

Do not collect date of birth, address, phone number, photograph or other
information unless a specific, documented purpose requires it.

### 13.2 Special-category data

Membership in some organisations may reveal special-category personal
data under GDPR Article 9, depending on the organisation's nature and
the context. This is especially important for organisations associated
with trade unions, political opinions, religion or similar protected
categories.

Before production: - Determine whether Article 9 data is involved. -
Identify an applicable Article 9 condition where required. - Review
whether a DPIA is necessary. - Avoid including organisation category or
sensitive membership details in Wallet passes, QR payloads, URLs,
analytics or partner validation pages.

### 13.3 Required organisational documentation

The organisation should have: - Privacy notice for members. - Data
processing agreement with LayerOne where applicable (GDPR Article 28). -
Documented purposes and lawful bases. - Retention schedule. - Data
subject request process. - Subprocessor list and transfer assessment
where applicable. - Security and incident handling procedure.

### 13.4 Member rights and deletion

Design the application to support: - Access/export of a member's
personal data. - Correction. - Erasure where legally applicable. -
Restriction where applicable. - Communication preference changes. -
Deactivation and token revocation.

Deletion must account for legitimate legal retention obligations. Do not
implement irreversible deletion without an explicit organisational
policy.

### 13.5 Email and marketing

-   Separate operational/contractual messages from marketing.
-   Do not infer marketing consent from membership or Wallet
    installation.
-   Store preference state and evidence/source.
-   Provide a working opt-out mechanism for communications where
    required.
-   Do not send marketing through Wallet merely because a member has a
    pass.
-   Confirm applicable Portuguese and EU electronic communications rules
    with the organisation.

------------------------------------------------------------------------

## 14. Frontend requirements

### 14.1 Administration area

Main navigation: - Dashboard - Members - Imports - Communications -
Organisation settings - Wallet integrations - Audit/activity
(restricted)

Members page: - Search by name, membership number or email. - Filter by
status and card state. - Pagination. - Clear status labels. - Bulk
invitation action. - Member detail and activity view.

Import page: - Download template. - Upload CSV. - Select
create-only/update-matching mode. - Preview changes and row errors. -
Confirm import. - View import result.

Wallet settings: - Show integration state: not configured, pending,
active, error. - Never display private keys or secrets. - Explain
missing configuration and link to setup instructions. - Provide a safe
test operation where possible.

Communications: - Create simple announcement. - Choose purpose and
channel. - Preview audience count. - Test-send. - Confirm dispatch. -
View delivery status and failures.

### 14.2 Member card claim page

-   Mobile-first.
-   Organisation branding.
-   Clear member identity and card preview.
-   Apple Wallet and Google Wallet actions.
-   Explain that the card can be added without installing Membiq.
-   Clear expired/used invitation handling.
-   Avoid analytics and third-party scripts on token-bearing pages.

### 14.3 Validation page

-   Mobile-first and fast.
-   Large, unambiguous valid/invalid state.
-   Minimal member details.
-   No login.
-   No unnecessary navigation.
-   Noindex and no-store.
-   Accessible contrast and status text; do not rely on colour alone.

------------------------------------------------------------------------

## 15. Non-functional requirements

| Area | Requirement |
| --- | --- |
| Availability | Target 99.5% monthly for the initial hosted service, excluding planned maintenance and external provider outages |
| Performance | Typical admin API requests under 500 ms at pilot scale, excluding external provider calls |
| Validation | Aim for under 1 second for normal server-side validation, excluding mobile network latency |
| Scale | Initial 200 members; design should comfortably support at least tens of thousands without architectural redesign |
| Accessibility | Aim for WCAG 2.2 AA for core user journeys |
| Browser support | Current Safari on iOS, Chrome on Android and current desktop Chrome/Edge/Firefox |
| Observability | Structured logs, health checks, basic metrics and error tracking |
| Backup | Automated encrypted backups; restore test before production |
| Recovery | Define RPO/RTO with the organisation; initial proposal RPO 24h and RTO 8h, improve if required |
| Maintainability | Modular code, documented decisions, migrations and automated tests |
| Privacy | Data minimisation, retention and tenant isolation |

Performance targets must be measured, not merely asserted.

------------------------------------------------------------------------

## 16. Testing strategy

### 16.1 Unit tests

Cover: - Membership status transitions. - Validity date rules. -
Invitation token generation, expiry and consumption. - Validation
credential hashing, revocation and expiry. - Tenant authorization
rules. - CSV parsing and validation. - Campaign audience selection and
communication preferences. - Idempotency rules.

### 16.2 Integration tests

Use Testcontainers PostgreSQL.

Cover: - Repository tenant scoping. - Unique constraints. - Transaction
boundaries. - Import preview/commit. - Authentication and
authorization. - Outbox worker locking and retries. - Member status
change invalidating validation. - Pass lifecycle state.

### 16.3 Contract/provider tests

Use provider interfaces and test doubles for Apple, Google and email.

Tests must verify: - Correct mapping of domain data to provider
requests. - Error mapping. - Retry classification. - No duplicate
provider operations where idempotency is supported. - Secrets are not
included in logs or error output.

Do not claim real Wallet integration works based only on mocked tests.

### 16.4 End-to-end tests

At minimum: 1. Administrator logs in. 2. Imports a CSV with valid and
invalid rows. 3. Finds an imported member. 4. Sends invitation. 5.
Member claims card in test provider mode. 6. QR validation returns
valid. 7. Administrator suspends member. 8. The same QR now returns
invalid. 9. Administrator reactivates/reissues as appropriate. 10.
Communication preferences prevent a disallowed campaign delivery.

### 16.5 Manual device tests

Before production: - Add Apple pass on a real supported iPhone. - Add
Google Wallet pass on a real supported Android device. - Scan both QR
codes using a separate phone. - Test expired and revoked passes. - Test
provider update behaviour. - Test certificate/service-account failure
handling. - Test mobile layout in Safari and Chrome.

------------------------------------------------------------------------

## 17. CI/CD and development workflow

### 17.1 Local development

Provide: - Docker Compose for PostgreSQL and any required local
dependencies. - `.env.example` with names and descriptions only, no real
secrets. - One-command backend startup. - One-command frontend
startup. - Flyway migration on startup in development. - Seed data
clearly marked as non-production. - Local fake Wallet and email
providers.

### 17.2 CI pipeline

On pull request: 1. Backend compile. 2. Backend unit tests. 3. Backend
integration tests with PostgreSQL. 4. Frontend lint. 5. Frontend type
check. 6. Frontend tests. 7. Production build. 8. Dependency/security
scan. 9. Container build validation if Dockerfiles exist.

On main branch: - Repeat required checks. - Build immutable
artefacts/images. - Deploy to staging. - Run smoke tests. - Production
deployment requires an explicit approval or documented release policy.

### 17.3 Database migrations

-   Use Flyway.
-   Never edit a migration that has already been applied in a shared
    environment.
-   Test migrations against an empty database and a previous-version
    database.
-   Document rollback/recovery strategy; do not assume every schema
    migration can be reversed safely.

------------------------------------------------------------------------

## 18. Deployment and operations

### 18.1 Environments

-   Local development.
-   Staging with test data and sandbox/test Wallet credentials where
    available.
-   Production with organisation-owned credentials and real member data.

Never copy production member data into local development. Use synthetic
data.

### 18.2 Production checklist

-   Domain and DNS configured under `layerone.pt` or an agreed customer
    subdomain.
-   HTTPS active.
-   Database access restricted.
-   Secrets configured in secret manager.
-   Email sender domain verified.
-   SPF, DKIM and DMARC configured.
-   Apple integration credentials configured and tested.
-   Google issuer/API configuration approved and tested.
-   Administrator MFA enabled and verified.
-   Backups enabled and restore tested.
-   Monitoring and alerting active.
-   Privacy notice and data processing agreement approved.
-   Retention policy configured.
-   Incident contact and escalation path documented.
-   Production CSV import reviewed by the organisation.

### 18.3 Suggested URL structure

Possible initial structure: - `admin.layerone.pt` --- platform
administration, if the domain arrangement is approved. -
`membiq.layerone.pt` --- member claim and validation pages. -
`api.membiq.layerone.pt` --- API.

Alternatively, use one application origin with `/admin`, `/claim` and
`/v` routes to reduce infrastructure complexity. Choose one approach and
document it before deployment. Do not assume these hostnames are already
configured or available.

### 18.4 Backups

-   Automated encrypted PostgreSQL backups.
-   Document backup retention.
-   Restrict backup access.
-   Test restore into an isolated environment.
-   Ensure secrets and Wallet credentials have independent
    recovery/rotation procedures.
-   A backup is not considered verified until a restore test succeeds.

------------------------------------------------------------------------

## 19. Commercial and operational model

The pilot should validate product value before investing in complex
billing.

Initial commercial model to evaluate: - One-time onboarding/setup fee. -
Monthly subscription based on organisation size and enabled modules. -
Core membership cards and validation in the base tier. - Member
engagement and campaign features in a higher tier.

Do not implement billing, subscription enforcement or automated
invoicing in the first release unless explicitly approved.

The organisation should own its Apple Developer and Google Wallet issuer
accounts. LayerOne should charge for software, hosting, support and
implementation, not obscure third-party account costs.

------------------------------------------------------------------------

## 20. Delivery roadmap

The roadmap is a planning estimate, not a commitment. External account
approvals and certificate setup can extend calendar time.

### Milestone 0 --- Discovery and project foundation

Deliver: - Repository setup. - `AGENTS.md`. - Architecture overview and
initial ADRs. - Confirmed member CSV schema. - Card design. - Provider
account setup checklist. - GDPR/controller-processor assumptions
documented. - Development environment and CI skeleton.

Acceptance: - Backend and frontend run locally. - PostgreSQL starts with
Docker Compose. - Initial Flyway migration runs. - CI builds both
applications.

### Milestone 1 --- Organisation, authentication and members

Deliver: - Organisation configuration. - Administrator login. - Role
checks. - Member CRUD and search. - Membership status transitions. -
Audit events. - Tenant-scoping tests.

Acceptance: - Admin can manage members. - Duplicate membership numbers
are rejected within an organisation. - Cross-tenant access tests pass.

### Milestone 2 --- CSV import and invitations

Deliver: - CSV template. - Preview and commit workflow. - Row-level
errors. - Invitation token lifecycle. - Email provider integration. -
Invitation templates and delivery history.

Acceptance: - Import a representative 200-member file. - Invalid rows
are reported. - Invitation links are single-use and expire. - Logs do
not expose raw tokens.

### Milestone 3 --- QR validation and pass domain

Deliver: - Validation credential generation and hashing. - Public
validation page/API. - Pass domain model and lifecycle. - Revocation and
reissue. - Validation event history. - Fake Wallet provider for
automated tests.

Acceptance: - Valid member returns valid. - Suspended/terminated/expired
member returns invalid. - Revoked token returns invalid. - QR token
contains no personal information.

### Milestone 4 --- Google Wallet

Deliver: - Google issuer setup documentation. - Google Wallet adapter. -
Generic pass/class/object implementation based on current API. - Add to
Google Wallet link. - Real-device test.

Acceptance: - A test member can add the pass to Google Wallet. - QR
validation works. - Pass update/revocation behaviour is verified and
documented. - Message functionality is enabled only if issuer
eligibility and current rules permit it.

### Milestone 5 --- Apple Wallet

Deliver: - Apple Developer/Pass Type ID setup documentation. - Pass
generation and signing. - Download flow. - Update web service where in
scope. - Real-device test.

Acceptance: - A test member can add the pass to Apple Wallet. - QR
validation works. - Certificate handling and update behaviour are
verified. - Operational certificate renewal process is documented.

### Milestone 6 --- Member engagement

Deliver: - Communication preferences. - Simple campaign creation and
preview. - Email campaign dispatch. - Google Wallet message adapter, if
enabled. - Apple pass update workflow for legitimate pass updates. -
Delivery status and error handling.

Acceptance: - Test send works. - Audience count is visible before
dispatch. - Opt-outs/preferences are respected. - Provider quotas and
restrictions are enforced. - Duplicate sends are prevented.

### Milestone 7 --- Production hardening and pilot

Deliver: - Security review. - Privacy and retention configuration. -
Backup/restore test. - Monitoring and alerting. - Production
deployment. - Admin documentation and handover. - Real member import
after approval.

Acceptance: - All critical user journeys pass. - Both Wallet
integrations pass real-device tests. - Partner validation works without
account/app installation. - Restore test succeeds. - Organisation
accepts the operational handover.

------------------------------------------------------------------------

## 21. Definition of Done

A feature is done only when: - Acceptance criteria are met. - Backend
validation and authorization are implemented. - Tenant isolation is
preserved. - Automated tests are added and pass. - Error handling is
implemented. - Logs do not expose secrets or unnecessary personal
data. - API and user-facing behaviour are documented. - Database
migration is included where required. - Accessibility and responsive
behaviour are considered. - No hard-coded production credentials
exist. - The relevant README/operations documentation is updated.

A Wallet feature is not done until tested with the real provider and a
real supported device. A mocked provider test is necessary but
insufficient.

------------------------------------------------------------------------

## 22. Initial acceptance criteria for the pilot

The pilot is acceptable when all of the following are true:

1.  An administrator can sign in securely.
2.  The organisation can configure its logo and card branding.
3.  An administrator can import up to 200 members from the documented
    CSV.
4.  Import preview identifies duplicates and invalid rows before
    committing.
5.  An administrator can search and manage members.
6.  An administrator can invite a member using the email already on
    file.
7.  The invitation link expires and cannot be reused.
8.  The member can add a pass to Apple Wallet on a supported iPhone.
9.  The member can add a pass to Google Wallet on a supported Android
    device.
10. The pass displays the agreed minimum information and an opaque QR
    code.
11. A partner can scan the QR with an ordinary phone camera.
12. The validation page displays a clear valid/invalid result.
13. Suspending or terminating a member makes future validation fail
    immediately.
14. Revoking a pass invalidates its QR credential.
15. The administrator can reissue a card.
16. The organisation can send administrative email.
17. The architecture supports Google Wallet messages and Apple pass
    updates without pretending they are identical push channels.
18. Communication preferences and purpose are stored.
19. Cross-organisation data access is prevented by automated tests.
20. Backups and restore are documented and tested.
21. No unnecessary personal information is exposed to partner staff.
22. The organisation has approved the privacy notice, data processing
    terms and retention policy.

------------------------------------------------------------------------

## 23. Open decisions and assumptions

The coding agent must keep these visible and avoid silently inventing
answers.

| Decision | Initial recommendation | Owner |
| --- | --- | --- |
| Frontend rendering | React + TypeScript SPA | Product owner |
| Backend | Java + Spring Boot modular monolith | Product owner/engineering |
| Database | PostgreSQL | Engineering |
| Hosting | EU provider after security/DPA review | Product owner |
| Initial tenancy | Shared schema with `organization_id` | Engineering |
| Initial organisation | One pilot organisation | Product owner |
| Member source | CSV export from existing spreadsheet | Organisation |
| Member identifier | Existing membership number | Organisation |
| Card validity | Optional `valid_until`; membership status remains authoritative | Organisation |
| Partner identity check | Name and possibly masked membership number | Organisation |
| Validation log retention | To be approved | Organisation |
| Invitation expiry | 72 hours initially | Product owner |
| Apple account ownership | Organisation | Organisation |
| Google issuer ownership | Organisation | Organisation |
| Email provider | Select after cost, EU processing and deliverability review | Product owner |
| Campaigns in pilot | Basic email; Wallet messaging subject to provider setup | Product owner |
| Admin MFA | Required before production; TOTP recommended | Product owner |
| Public hostname | Decide between one origin or subdomains under `layerone.pt` | Product owner |

### Questions that must be resolved before production

1.  What is the exact legal name and type of the pilot organisation?
2.  Does membership reveal special-category data under GDPR Article 9?
3.  Which fields are present in the existing spreadsheet?
4.  Is the membership number stable and never reused?
5.  What should happen when a member's email changes?
6.  Should partners see the full membership number or a masked value?
7.  Does the organisation require a validity date on the card?
8.  Who approves member communications and campaign content?
9.  What is the retention period for validation and audit records?
10. Who owns and administers Apple and Google accounts?
11. What is the budget for hosting, email and third-party accounts?
12. Who provides first-line support to members and partner businesses?

------------------------------------------------------------------------

## 24. Guidance for Codex / Claude execution

Use the following sequence rather than asking the agent to build the
entire platform in one pass.

### First prompt

> Read `SPECIFICATION.md` in full. Inspect the repository. Do not implement features yet.
> Produce an implementation plan with milestones, risks, unresolved
> decisions, proposed ADRs, and a list of external accounts/secrets
> needed. Identify any requirements that conflict with current Apple
> Wallet, Google Wallet, Spring Boot or Java documentation. Do not
> weaken requirements without explicitly calling it out.

### Subsequent prompts

For each milestone:

> Implement only Milestone N from `SPECIFICATION.md`. First summarise the
> scope and acceptance criteria. Make the smallest coherent vertical
> slice. Add migrations, automated tests and documentation. Run all
> relevant checks. Do not implement later milestones or add
> infrastructure that is not justified. At the end, report completed
> criteria, test results, changed files, risks and manual setup steps.

### Review prompt

> Review the implementation against `SPECIFICATION.md`. Focus on tenant
> isolation, authorization, token handling, GDPR data minimisation,
> idempotency, provider integration correctness, error handling and
> missing tests. Identify concrete defects with file and line
> references. Do not make changes until the findings are presented.

### Security review prompt

> Perform a security-focused review of the current code against `SPECIFICATION.md`. Assume an
> attacker can manipulate every request parameter, URL, CSV file, QR
> token and organisation identifier. Check cross-tenant access, IDOR,
> token leakage, session security, CSRF, XSS, rate limits, logging,
> secret handling, file upload validation and provider credential
> storage. Report findings by severity and propose fixes.

------------------------------------------------------------------------

## 25. Official documentation to consult during implementation

The agent must use current official documentation, not rely on this
document for version-specific API details.

-   Spring Boot: https://docs.spring.io/spring-boot/
-   Spring Security: https://docs.spring.io/spring-security/reference/
-   Java: https://dev.java/ and
    https://www.oracle.com/java/technologies/
-   PostgreSQL: https://www.postgresql.org/docs/
-   Flyway: https://documentation.red-gate.com/flyway
-   React: https://react.dev/
-   Vite: https://vite.dev/guide/
-   Apple Wallet passes:
    https://developer.apple.com/documentation/walletpasses
-   Apple PassKit Web Service:
    https://developer.apple.com/documentation/walletpasses/adding-a-web-service-to-update-passes
-   Google Wallet API: https://developers.google.com/wallet
-   Google Wallet Generic Pass:
    https://developers.google.com/wallet/generic
-   Google Wallet messages:
    https://developers.google.com/wallet/generic/use-cases/engage
-   GDPR text: https://eur-lex.europa.eu/eli/reg/2016/679/oj

If an official documentation URL has moved, find the current official
equivalent and record it in an ADR or implementation note.

------------------------------------------------------------------------

## 26. Product naming and brand usage

Product name: **Membiq**\
Brand presentation: **LayerOne Membiq**\
Primary domain: `layerone.pt`

Use: - `LayerOne Membiq` in formal product descriptions. - `Membiq` in
compact UI headings and product references. - `LayerOne` as the parent
brand.

Suggested short description:

> LayerOne Membiq helps organisations manage digital membership cards,
> validate members and communicate with their community.

Do not assume `membiq.pt`, `membiq.com` or any other domain is
available. The known parent domain is `layerone.pt`; choose and verify
the final product hostname before production.

------------------------------------------------------------------------

## 27. Final implementation principle

Build the smallest reliable platform that can issue, validate, revoke
and update digital membership cards for the pilot organisation. Keep
Apple Wallet, Google Wallet, email and future communication channels
behind clear provider interfaces. Preserve tenant isolation and privacy
from the first migration. Avoid speculative features, microservices and
unnecessary infrastructure.

The product's differentiator is not the QR code itself. It is the
combination of simple member administration, trusted real-time
validation, digital Wallet passes and a controlled member-engagement
channel.

------------------------------------------------------------------------
