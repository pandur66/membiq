# Agent instructions — LayerOne Membiq

Read `SPECIFICATION.md` in full, then `docs/planning/implementation-plan.md`. They are the baseline; do not silently
change requirements — record proposed changes as ADRs/decisions.

## Working rules

- Implement **one milestone at a time** (plan §6). Smallest runnable vertical slice; migrations, tests and docs with every feature.
- At the end of each milestone report: criteria met, files changed, commands run and their real results, risks, manual steps.
- Language: **code, identifiers and technical docs in English; user-facing copy in European Portuguese (pt-PT).**
- Never commit secrets, private keys, certificates, `.env` files or production member data. Use synthetic data only.
- Never put tokens, passwords or full invitation URLs in logs, audit metadata or errors.
- Do not fake Wallet integrations: use provider interfaces and explicit fake/sandbox implementations. A Wallet feature is
  not done until tested with the real provider on a real device.
- Tenant isolation: every tenant-owned table has `organization_id`; organisation context comes from the authenticated
  user's membership, never from a request parameter. Add negative cross-tenant tests.
- Flyway migrations are immutable once committed; add `V<n>__*.sql` instead of editing.
- Check current official documentation before provider/version-specific work; plan §5 facts were verified 2026-12-03.
- Do not commit, push or open PRs unless the user asks.

## Commands

Run from the repo root (subshells keep the working directory). lint/typecheck print nothing on success: check exit codes.

```bash
docker compose -f infra/docker/compose.yaml up -d --wait
(cd backend && ./mvnw -B verify)
(cd frontend && npm run lint && npm run typecheck && npm test && npm run build)
```

## Environment quirks (WSL)

- Java 25 only on `PATH` in interactive shells → `source ~/.sdkman/bin/sdkman-init.sh` in scripts.
- Node at `~/.local/node/bin` → `export PATH="$HOME/.local/node/bin:$PATH"` in non-login shells.
- Repo must stay on the Linux filesystem (`~/repos`), not `/mnt/*`.
- Spring Boot 4 uses split starters (`spring-boot-starter-webmvc`, `*-test` starters) and Testcontainers 2.x
  (`org.testcontainers.postgresql.PostgreSQLContainer`); Jackson 3 is the default. Do not copy Boot 3 snippets.
- Fonts must be self-hosted (no third-party assets on token-bearing pages).
- zsh does not split unquoted variables into words (`$FLAGS`); use arrays or functions in shell snippets. Exit codes through a pipe
  (`cmd | tail`) are the pipe's, not the command's: redirect to a file and check `$?` instead.

## Conventions added in M1

- Data access is plain SQL through `JdbcClient` (no JPA entities); every tenant-scoped statement takes `organization_id`, and the value
  comes from `CurrentUser` (the session), never from a path, query or body. Add a cross-tenant negative test for each new endpoint.
- Errors use `ApiException` and the §9.8 format (pt-PT `detail`, stable `code`). Do not put `@Validated` on controllers: MVC's method
  validation already returns the standard 400.
- Audit metadata keys are allowlisted in `AuditService`; extend the allowlist deliberately, never with free text or personal data.
- Tests extend `AbstractIntegrationTest` (Testcontainers; `MutableClock` replaces time; create your own random organisations and users).
  Mail is the in-memory `FakeEmailSender`. Never log tokens, passwords, TOTP secrets, recovery codes or reset links (`NoSecretsInLogsTests`).
- Frontend: SPA lives under `/admin` (router basename), user copy in pt-PT, status always icon + text + colour, fetch only through
  `lib/api.ts` (CSRF header, §9.8 errors). Tests mock `fetch` with `test/fetchMock.ts`.

## Conventions added in M2

- Tokens (invitation link, claim session) are 256-bit, `Tokens.generate()` / `Tokens.hash()`; only the hash is stored. Tokens travel in a URL
  fragment or a request body, **never in a path or query** (paths are echoed in the error `instance` and reach access logs).
- Anything queued through the outbox carries references only (member id, template name). The worker creates tokens at send time; do not put
  tokens, links or addresses in `outbox_job.payload` or `email_delivery`. New job types implement `OutboxHandler` and use `EmailSendException`.
- `EmailSender` has no real provider yet: `FakeEmailSender` (non-prod) and `DisabledEmailSender` (prod, fails permanently). Never "succeed" without sending.
- CSV: parse with `CsvParser`/`MemberCsvReader`; any CSV the app emits goes through `CsvWriter` (formula neutralisation). Error messages never echo cell values.
- Public (no-session) endpoints live under `/api/v1/public/**`, must be listed explicitly in `SecurityConfig`, rate limited before any lookup, answer
  generically, and address the organisation only through the public slug. Tests: `scheduling.enabled=false`, drive the worker with `outboxWorker.runOnce()`/`drainOutbox()`.
- Every new admin endpoint needs a cross-tenant negative test (other tenants' ids answer 404 or `NOT_FOUND`) and a no-session test.

## Conventions added in M3

- The raw validation token exists only inside `PassService.issueForClaim`: it goes into the QR URL handed to `WalletProvider` and nowhere else (not in
  responses, logs, audit, outbox or the DB; only the hash). Never add a code path that can read it back; see ADR 0011 for the open retry question (M5).
- Wallets are behind `WalletProvider`. `FakeWalletProvider` (non-prod) is explicitly fake and the UI says so; `DisabledWalletProvider` (prod) refuses. Do not
  make either "succeed" for a real wallet. Tests read the QR via `FakeWalletProvider.bySerial(...)` and must reset `failWith(null)`.
- Validity has one rule: `MembershipValidity` (org time zone, `valid_until` inclusive), evaluated on every scan; the expiry SQL in `MemberRepository.expireOverdue`
  mirrors it. Change both together. `PassLifecycle.runOnce()` is the job; tests call it directly.
- The public validation answer is name/number/date only when valid, `no-store`, `noindex`, rate-limited before any lookup, no enumeration endpoint, and
  `validation_event` stores no client data. Any new public endpoint is added explicitly to `SecurityConfig`.
- `/v` is matched exactly in the SPA entry and in the Vite fallback (never `startsWith('/v')`: `/v3/api-docs`). The page validates again on `hashchange`.

## Structure

Backend packages live under `pt.layerone.membiq` (one package per business module, see spec §7.4). Provider-specific
code (Apple, Google, email) stays behind interfaces. Frontend features live under `frontend/src/features/`.
