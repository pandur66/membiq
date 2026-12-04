# Imports, invitations and email delivery (Milestone 2)

Decisions: [ADR 0010](../architecture/decisions/0010-csv-import-invitations-and-outbox.md), [ADR 0004](../architecture/decisions/0004-import-and-invitation-rules.md).
CSV format: [`../product/member-csv-schema.md`](../product/member-csv-schema.md).

## Settings

| Property / variable | Default | Purpose |
| --- | --- | --- |
| `membiq.import.max-rows` / `MEMBIQ_IMPORT_MAX_ROWS` | 2000 | Data rows per CSV |
| `membiq.import.max-bytes` | 1048576 | Upload size; keep ≤ `spring.servlet.multipart.max-file-size` |
| `membiq.import.preview-ttl` | 2h | Time to confirm a preview; staged rows are deleted afterwards |
| `membiq.invitations.ttl` | 72h | Validity of an invitation link |
| `membiq.invitations.claim-session-ttl` | 30m | Claim session after the link is opened |
| `membiq.outbox.*` | batch 10, 6 attempts, backoff 1m→1h, lock timeout 10m | Worker behaviour |
| `membiq.scheduling.enabled` | true | Disables the outbox worker and housekeeping when false (tests) |
| `MEMBIQ_PUBLIC_BASE_URL` | `http://localhost:5173` | Origin of the links in emails (`<origin>/claim/<slug>#token=…`); https in prod |

## Email provider status

There is **no real email provider yet**. Development uses `FakeEmailSender` (in memory; set `MEMBIQ_MAIL_FAKE_OUTBOX_DIR` to write each
message, including the link, as a file). With `SPRING_PROFILES_ACTIVE=prod` the `DisabledEmailSender` refuses every message
(`EMAIL_PROVIDER_NOT_CONFIGURED`): invitations then end as FAILED in the **Envios** screen. Before the pilot: choose a provider
([`../providers/email-setup.md`](../providers/email-setup.md)), implement `EmailSender` for it (return the provider message id; map
errors to `EmailSendException` transient/permanent; use `OutgoingEmail.idempotencyKey` if the provider supports it) and verify SPF/DKIM/DMARC.

## Operating the outbox

- **Envios** (`/admin/deliveries`) lists jobs with status, attempts and error codes; FAILED jobs can be retried. Error codes seen so far:
  `EMAIL_PROVIDER_NOT_CONFIGURED`, `MEMBER_NOT_ELIGIBLE` (member suspended/without email when the job ran), `INTERNAL_ERROR`, `ATTEMPTS_EXHAUSTED`.
- A job in PROCESSING for more than 10 minutes (crashed instance) is picked up again automatically.
- Delivery is at-least-once: after an ambiguous failure a member may receive two emails; only the newest link works.
- Logs contain job ids and error codes only, never addresses, links or tokens.

## Serving the claim page

The invitation link opens `<origin>/claim/<slug>#token=…`, a route of the same SPA bundle. The Vite dev server rewrites `/claim/*` to the SPA.
**In production the web server must return the SPA `index.html` for `/claim/*`** (and keep `Referrer-Policy: no-referrer`, no third-party
assets); this belongs to the hosting work in M7 ([`deployment.md`](deployment.md)).

## Data kept

| Data | Kept | Note |
| --- | --- | --- |
| Uploaded CSV file | never | Parsed in memory |
| Staged import rows | until commit or preview expiry (2 h), purged hourly | Contain member data |
| Import job summary | until a retention policy exists | Counts and row errors, no member data |
| Invitations | until a retention policy exists | Token hash only; retention period pending ([`privacy-and-retention.md`](privacy-and-retention.md)) |
| Claim sessions | deleted one day after expiry | Hash only |
| Outbox jobs / delivery history | until a retention policy exists | No recipient address, no link |
