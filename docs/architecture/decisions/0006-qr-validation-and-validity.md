# ADR 0006 — QR payload, replay risk and validity evaluation

Status: Accepted (2026-12-03) · Plan: D11, D12, D13

## Decision
- **D11** QR encodes `https://<host>/v#<token>`. The fragment is not sent to the server, logs or referrers; the page POSTs the
  token to `/api/v1/public/validation`. Responses use `Cache-Control: no-store`. **Requires a real-device test** (iOS Camera,
  Android Camera/Lens) that fragments are preserved — scheduled for M3.
- **D12** Accepted risk: a screenshot of a QR can be replayed (Apple has no rotating barcode). Mitigation: server-side status on
  every scan plus the partner's visual name check.
- **D13** `valid_until` is evaluated at validation time; a scheduled job synchronises member status and Wallet state.
  Wallet content is never the source of truth.
