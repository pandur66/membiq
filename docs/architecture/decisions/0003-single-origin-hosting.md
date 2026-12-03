# ADR 0003 — Single-origin hosting

Status: Accepted (2026-12-03) · Plan: D3

## Decision
One application origin serves `/admin`, `/claim`, `/v` and `/api/v1`. In development the Vite dev server proxies `/api` and
`/actuator` to the backend so the browser still sees one origin.

## Consequences
Simpler cookies, CSRF and CSP; no CORS surface. The final hostname under `layerone.pt` is still pending (plan §3, "Still pending").
Token-bearing pages must set a strict `Referrer-Policy` and load no third-party assets.
