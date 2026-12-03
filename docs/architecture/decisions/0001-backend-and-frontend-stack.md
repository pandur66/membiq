# ADR 0001 — Backend and frontend stack

Status: Accepted (2026-12-03) · Plan: D1, D2

## Context
Spec §7 proposes Java + Spring Boot and React/TypeScript/Vite/Tailwind, subject to a compatibility check at implementation time.

## Decision
- Java 25 (LTS) + Spring Boot 4.2.0 (OSS support to 2027-12-31; 4.0.x ends 2026-12-31) + Maven wrapper, PostgreSQL 18, Flyway,
  Testcontainers 2.x. Generated from start.spring.io; versions pinned through the Boot BOM.
- React 19 + TypeScript + Vite 8 + Tailwind CSS 4, Vitest + Testing Library, oxlint.
- Modular monolith; no microservices, Redis or broker.

## Consequences
Boot 4 starter/test-starter names and Jackson 3 differ from Boot 3 examples. Dependency updates are deliberate.
