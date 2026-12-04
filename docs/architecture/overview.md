# Architecture overview

Layered modular monolith (SPECIFICATION.md §6): presentation (REST + SPA), application (use cases, authorization,
transactions), domain, infrastructure (JPA, email, Apple/Google adapters). Single origin serves `/admin`, `/claim`, `/v`
and `/api/v1` (ADR 0003). PostgreSQL with shared schema and `organization_id` on tenant tables (ADR 0005).

State at Milestone 0:

- `backend/` — Spring Boot app with Flyway baseline `V1__baseline.sql` (no business tables yet), Actuator exposing only `health`.
- `frontend/` — Vite/React/TS/Tailwind shell with a dev proxy to the backend.
- `infra/docker/compose.yaml` — PostgreSQL 18 for local development.

Business modules (organization, identity, member, membership, pass, verification, communication, audit) are created
in their milestones; see the plan §6.

State at Milestone 2 (adds to M1): packages `imports` (two-phase CSV import), `invitation` (member invitations, claim session, new-link
request), `outbox` (PostgreSQL job queue, worker, delivery history) and `mail` (EmailSender contract, fake and disabled implementations).
Flyway `V5` (import) and `V6` (invitations, claim sessions, outbox, email deliveries). See ADR 0010.
