# Apple Wallet — setup checklist (organisation-owned)

Sources and verification date: plan §5.3 (2026-12-03). Re-check official docs before implementing (Milestone 5).

- [ ] Organisation enrolled in the Apple Developer Program (organisation enrolment needs a **D-U-N-S number**; 99 USD/year; fee waivers for eligible non-profits). Account owned by the organisation, not an individual developer (D16).
- [ ] Pass Type ID created — one for production and one for staging (no documented sandbox).
- [ ] Pass Type ID certificate generated; private key stored in the secret manager, never in the repo or database columns (D15).
- [ ] Apple WWDR G4 intermediate certificate obtained.
- [ ] Organisation address, phone and email available for the pass back fields (DPLA Attachment 5 §2.3).
- [ ] Test iPhone available.
- [ ] Certificate expiry date recorded and monitored (validity period **unconfirmed**); renewal runbook written in M5.

Notes: update pushes work only in production; a visible notification requires `changeMessage` and must never be used for marketing.
