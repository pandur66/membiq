# ADR 0007 — Wallet credentials and account ownership

Status: Accepted (2026-12-03) · Plan: D15, D16

## Decision
- Each organisation owns its Apple Developer account/Pass Type ID and its Google Wallet issuer; LayerOne acts as service provider.
- Per-organisation credentials live in a secret manager and are referenced by ID from the database; private keys, certificates
  and service-account keys never go in ordinary columns, source control or logs.

## Consequences
Apple ownership becomes mandatory (DPLA forbids signing a third party's pass with your Pass Type ID) — proposed spec delta 1.
The secret manager is not chosen yet (hosting decision pending). Until then only fake providers exist.
