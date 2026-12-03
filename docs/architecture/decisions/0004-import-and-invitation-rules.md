# ADR 0004 — Import matching, default status and invitation claim flow

Status: Accepted (2026-12-03) · Plan: D7, D8, D9, D10

## Decision
- **D7** Import rows match on `membership_number` only. A shared email is a warning, not a rejection, in both modes.
- **D8** Rows without `status` need explicit administrator confirmation before being imported as `ACTIVE`.
- **D9** Opening the invitation link consumes the single-use token (hash stored only; default expiry 72 h) and creates a
  short-lived claim session (~30 min, HttpOnly cookie) allowing both wallets to be added and a failed download to be retried.
- **D10** Returning members use a "request a new link" flow: generic response, rate-limited, no account enumeration.

## Consequences
Supersedes the ordering in spec §4.3 step 9 vs §9.5 (plan §4 delta 6) and the email-uniqueness ambiguity (delta 5), pending
product-owner merge into the specification.
