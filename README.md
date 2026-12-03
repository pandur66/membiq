# LayerOne Membiq

Membership platform: digital membership cards (Apple/Google Wallet), QR validation and member communication.
Product baseline: [`SPECIFICATION.md`](SPECIFICATION.md). Implementation plan and decisions:
[`docs/planning/implementation-plan.md`](docs/planning/implementation-plan.md). Agent instructions: [`AGENTS.md`](AGENTS.md).

**Status:** Milestone 1 (organisation, authentication and members) implemented. Next: M2 (CSV import and invitations).

## Layout

| Path | Content |
| --- | --- |
| `backend/` | Spring Boot 4.2 / Java 25 modular monolith (Maven wrapper, Flyway, PostgreSQL) |
| `frontend/` | React 19 + TypeScript + Vite 8 + Tailwind 4 SPA |
| `infra/docker/` | Docker Compose for local dependencies (PostgreSQL) |
| `docs/` | Architecture decisions, operations, provider checklists, privacy, CSV and card design notes |
| `.github/workflows/` | CI (activates once a GitHub remote exists) |

## Prerequisites (WSL / Linux)

- Java 25 (Corretto via sdkman). It is only on `PATH` in interactive shells; in scripts run
  `source ~/.sdkman/bin/sdkman-init.sh` first.
- Node ≥ 22.12 (tested with 26 at `~/.local/node`; on `PATH` through `~/.profile`, so non-login scripts may need
  `export PATH="$HOME/.local/node/bin:$PATH"`).
- Docker with Compose. No local Maven needed (`./mvnw`).

## Run locally

```bash
# 1. Database (PostgreSQL 18, healthcheck included)
docker compose -f infra/docker/compose.yaml up -d --wait

# 2. Backend on :8080 (Flyway migrates on startup) — in its own terminal, from the repo root
(cd backend && ./mvnw spring-boot:run)

# 3. Frontend on :5173 (proxies /api and /actuator to :8080) — in another terminal, from the repo root
(cd frontend && npm install && npm run dev)     # open http://localhost:5173/admin/
```

### First sign-in

There is no default account. Create the first OWNER on the first start (variables are read once; remove them afterwards):

```bash
MEMBIQ_BOOTSTRAP_OWNER_EMAIL=owner@example.test \
MEMBIQ_BOOTSTRAP_OWNER_PASSWORD='choose-a-long-passphrase' \
MEMBIQ_BOOTSTRAP_ORGANIZATION_NAME='My Organisation' \
  (cd backend && ./mvnw spring-boot:run)
```

Sign in at `/admin/`; the app asks you to enrol an authenticator app (TOTP) and shows 10 one-time recovery codes. MFA is required by
default (`MEMBIQ_MFA_REQUIRED=false` is for local development only). Details, MFA reset and lockout:
[`docs/operations/admin-accounts-and-mfa.md`](docs/operations/admin-accounts-and-mfa.md). Emails (password reset, invitations) go to an
in-memory fake until M2; set `MEMBIQ_MAIL_FAKE_OUTBOX_DIR` to read the links as files. API description (signed-in admin, not in `prod`):
`/v3/api-docs`.

Health check: `curl localhost:8080/actuator/health`. Only `health` is exposed, without details.
Stop the database with `docker compose -f infra/docker/compose.yaml down` (add `-v` to also delete local data).

Configuration is read from environment variables; defaults match Compose, so no `.env` is needed. To override,
see the instructions in [`.env.example`](.env.example) (nothing loads `.env` automatically; the database password only
applies to a fresh volume). Never commit `.env`, keys, certificates or real member data.

## Checks (same commands as CI; run from the repo root)

```bash
(cd backend && ./mvnw -B verify)         # compile + tests (Testcontainers needs Docker)
(cd frontend && npm run lint && npm run typecheck && npm test && npm run build)
```

## Documentation

- [Architecture decisions](docs/architecture/decisions/README.md)
- [Architecture overview](docs/architecture/overview.md)
- [Operations](docs/operations/) — [administrator accounts and MFA](docs/operations/admin-accounts-and-mfa.md); deployment, backups/restore, incident response, privacy and retention (skeletons)
- [Provider setup checklists](docs/providers/) — Apple Wallet, Google Wallet, email
- [Privacy assumptions](docs/privacy/controller-processor-assumptions.md)
- [Member CSV schema](docs/product/member-csv-schema.md) · [Card design](docs/product/card-design.md)
