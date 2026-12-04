# ADR 0010 — CSV import, member invitations, claim session and outbox

Status: Accepted by the implementation (2026-12-04, Milestone 2); items marked **needs confirmation** are proposals for the
product owner · Plan: D7–D10 · Spec §4.2, §4.3, §5.6, §6.6, §6.7, §9.4, §9.5, §12.2 · Builds on ADR 0004 and ADR 0009

## Import

- **Two phases.** `POST /admin/imports/preview` (multipart `file`, `mode`, `delimiter`) validates the whole file and stages the
  accepted rows in `import_row`; `POST /admin/imports/commit` takes the job id. The uploaded file is never stored. Staged rows
  contain member data, so they are deleted on commit, on failure, and by an hourly job once the preview has expired (2 h).
- **Modes (D7).** `CREATE_ONLY` rejects rows whose `membership_number` exists. `UPDATE_MATCHING` updates the member with that number.
  The match key is the membership number only; a shared email is a **warning** (`SHARED_EMAIL`), never a rejection, in both modes.
- **Update mode rejects non-matching rows** (`MEMBERSHIP_NUMBER_NOT_FOUND`) instead of creating them. **Needs confirmation:** the
  spec (§4.2) says update mode "updates existing records"; creating unmatched rows would let a typo create a member.
- **Blank optional cells never clear data.** In update mode a blank or missing `status`, `valid_until` or `external_reference`
  leaves the stored value alone (clearing through CSV is not supported). **Needs confirmation.**
- **Status rules apply to imports.** An update row with a different `status` goes through the ADR 0009 transition table; an invalid
  transition, or reinstating a TERMINATED member (which needs a reason), is a row error with `STATUS_TRANSITION_NOT_ALLOWED`.
  Applied changes write a `membership_event` (reason "Importação CSV").
- **D8.** A *new* row without a status (missing column or empty cell) becomes ACTIVE only if the commit request carries
  `confirmDefaultStatusActive: true`; otherwise `DEFAULT_STATUS_NOT_CONFIRMED`. Update rows without a status keep their status.
- **No silent partial import.** If any row was rejected, commit needs `skipRejectedRows: true` (the UI states the count); without it
  the answer is `REJECTED_ROWS_NOT_ACKNOWLEDGED` and nothing is imported. Accepted rows are applied **all or nothing** in one transaction.
  **Needs confirmation:** the alternative is to block the commit entirely while errors exist.
- **Duplicates inside the file.** Every occurrence of a repeated membership number is rejected (`DUPLICATE_IN_FILE`); picking one
  silently could import the wrong person.
- **Staleness.** Commit re-reads the members it touches and refuses (`IMPORT_STALE`, 409, nothing applied) if a member was created
  or changed since the preview. Committing twice returns the first outcome (idempotent); the job row is locked while committing.
- **Format.** UTF-8 with or without BOM, strictly decoded (Windows-1252 is refused with "guarde como CSV UTF-8"); comma or semicolon
  (auto-detected from the header, or chosen); header names case-insensitive; unknown columns are ignored with a warning (data
  minimisation); at most `membiq.import.max-rows` (2000) data rows and `membiq.import.max-bytes` (1 MiB) per file. Dates are
  **ISO `AAAA-MM-DD` only** (Excel in pt-PT may rewrite dates as `DD/MM/AAAA`: format the column as text or use the template).
  Row numbers are spreadsheet rows (header = 1). Cells starting with `=` or `@`, and control characters, are rejected.
  Error messages never echo cell values.
- **Upload checks.** `.csv` extension and a text content type (`text/csv`, `text/plain`, `application/csv`,
  `application/vnd.ms-excel`, `application/octet-stream`), NUL bytes refused, size and row limits (413 for oversize).
- **CSV out.** Everything the application emits as CSV (the template) goes through `CsvWriter`, which neutralises cells starting
  with `= + - @ TAB CR`. Any future export must use it. The template contains the header only (a sample row would be imported by mistake).
- **Audit.** One `IMPORT_COMMITTED` event per import with counts and mode (allowlisted keys); no per-row audit and no member data.

## Invitations and claim session (D9, D10)

- **Token at send time.** The outbox job references the member only. The worker generates the 256-bit token when it sends,
  stores the SHA-256 in `invitation`, and puts the raw value only in the email. Each attempt revokes the previous pending link and a
  failed hand-over revokes its own, so **at most one link is usable per member** (unique index) and an undelivered link is never valid.
  Consequence: a retry after an ambiguous failure (timeout after the provider accepted) can deliver two emails; only the last link works.
- **Tokens never travel in paths.** Spec §9.5 lists `/claim/{token}` and `/public/claims/{token}/consume`. Paths reach access
  logs and are echoed in the error `instance` field, so the link is `…/claim/<organisation-slug>#token=<token>` (the fragment is not
  sent to servers or referrers, same idea as D11 and the password-reset link) and the page POSTs the token to
  `POST /api/v1/public/claims/consume` in the body. Delta to spec §9.5, **needs confirmation**.
- **Consumption.** One `UPDATE … WHERE status='PENDING' AND expires_at > now AND member ACTIVE RETURNING` makes the link single-use
  and race-free. A suspended member's link is refused without being burnt. Every failure (unknown, used, expired, revoked) answers
  the same `INVITATION_INVALID`. Default validity 72 h (`membiq.invitations.ttl`). EXPIRED is derived from `expires_at`, not stored.
- **Claim session.** Consuming creates a `claim_session` (30 min, `membiq.invitations.claim-session-ttl`): random value in the cookie
  `MEMBIQ_CLAIM` (`HttpOnly`, `Secure`, `SameSite=Strict`, `Path=/api/v1/public/claims`), only its hash stored. It is not an
  administrator session and authorises only `GET /api/v1/public/claims/session` (card preview: organisation, member name, masked
  number `•••142`, validity; no email). Wallet endpoints are M3+; the claim page said so explicitly instead of faking buttons (superseded in M3: wallet buttons now use the explicit fake provider, ADR 0011).
- **Tokens and addresses.** Changing a member's email revokes pending links (event `MemberEmailChanged`).
- **D10 request a new link.** `POST /api/v1/public/claims/request-link` with `organizationSlug`, `membershipNumber` and `email`
  always answers 202 with an empty body. Rate limits (10/h per address, 3/15 min per target) run before any lookup. The
  organisation is addressed by its **public slug** because public callers have no session; the member must match **both** the
  number and the stored email (case-insensitive), so a shared email can never trigger mail for other members. Delivery is
  asynchronous, which also evens out response times. **Residual risk:** a genuine request creates one extra row, so timing and the
  rate-limit counter are not perfectly identical; account existence is not otherwise observable.
- **Administrator invitations** (`POST /admin/invitations`, `POST /admin/members/{id}/invite`) skip members that are not ACTIVE or
  have no email, with a reason per member; other organisations' ids look like missing ones (`NOT_FOUND`, or 404 on the single endpoint).
  60 requests/hour per administrator; optional `Idempotency-Key` makes a replay a no-op.

## Outbox and email

- PostgreSQL `outbox_job` (unique `(organization_id, deduplication_key)`; one in-flight job per member and type) and a scheduled
  worker (`OutboxWorker`, every 5 s). Claiming uses `FOR UPDATE SKIP LOCKED` so several instances get disjoint jobs; a job stuck
  in PROCESSING longer than `lock-timeout` (10 min) is taken over. Delivery is at-least-once; the email is sent outside any database transaction.
- Backoff `1 min × 2^(attempt-1)`, capped at 1 h, 6 attempts, then FAILED (visible in the **Envios** screen, retryable by an
  administrator). Permanent errors fail immediately. Every attempt is a row in `email_delivery` (outcome, provider message id, error code);
  **the recipient address is not stored** there.
- `EmailSender.send` now returns the provider message id and throws `EmailSendException` (transient/permanent). `DisabledEmailSender`
  (profile `prod`) fails permanently with `EMAIL_PROVIDER_NOT_CONFIGURED` instead of dropping messages, so nothing is recorded as sent.
  **No real provider exists yet** (provider not chosen, plan §3): production cannot send email until an adapter is added behind
  `EmailSender`. Development and tests use the explicit `FakeEmailSender`.
- M1 security emails (password reset, administrator invitation) still call `EmailSender` directly and are not in the delivery history. **Needs confirmation** whether to move them to the outbox in M6/M7.
- Scheduling is on by default; `membiq.scheduling.enabled=false` turns off the worker and housekeeping (tests do this and call `runOnce()`).

## Consequences

- Membership numbers are unique per organisation only, so public flows need the organisation slug.
- Single instance remains the assumption for rate limiters and sessions (ADR 0005); the outbox itself is safe with several instances.
- Production serving of `/claim/*` (SPA fallback to `index.html`) must be configured with the hosting work of M7.
