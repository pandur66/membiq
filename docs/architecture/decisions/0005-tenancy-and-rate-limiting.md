# ADR 0005 — Shared-schema tenancy and in-memory rate limiting

Status: Accepted (2026-12-03) · Plan: D14 · Spec §6.5

## Decision
- Shared database and schema; `organization_id` on every tenant-owned table; unique constraints include `organization_id`.
  Organisation context is taken from the authenticated user's membership. PostgreSQL RLS is not introduced in the pilot.
- Rate limiting (login, reset, invitation request, public validation) is **in-memory and per instance**; no Redis.

## Limits and consequences
With more than one application instance the effective limit multiplies by instance count and resets on restart. Acceptable
for a single-instance pilot; revisit before horizontal scaling (M7 review).
