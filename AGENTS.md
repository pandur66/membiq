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

## Structure

Backend packages live under `pt.layerone.membiq` (one package per business module, see spec §7.4). Provider-specific
code (Apple, Google, email) stays behind interfaces. Frontend features live under `frontend/src/features/`.
