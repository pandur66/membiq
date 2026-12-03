# Google Wallet — setup checklist (organisation-owned)

Sources and verification date: plan §5.2 (2026-12-03). Re-check official docs before implementing (Milestone 4).

- [ ] Google Pay & Wallet Console issuer account owned by the organisation (D16).
- [ ] Business profile completed; **publishing access requested** (accounts start in demo mode: test users only, titles prefixed "[TEST ONLY]"). On the pilot's critical path.
- [ ] Google Cloud project with the Google Wallet API enabled.
- [ ] Service account created and granted **Developer** access on the issuer; key stored in the secret manager (D15).
- [ ] Test Google accounts and an Android device.
- [ ] Article 9 / AUP check: whether name + membership number needs the Generic Private pass or explicit Google permission (**unconfirmed**; resolve spec §23 Q2 first).
- [ ] Confirm API pricing, message eligibility and quotas (3 notifying messages / 24 h; scope **unconfirmed**).
