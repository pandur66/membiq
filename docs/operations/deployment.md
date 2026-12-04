# Deployment (skeleton)

Status: **not yet defined** — completed in Milestone 7. Hosting provider, public hostname and secret manager are pending decisions.

To document: environments (local / staging / production); single-origin routing (ADR 0003); required environment variables
(see `.env.example`); secret provisioning; Flyway migration on deploy and recovery strategy (spec §17.3); smoke tests;
production approval policy; production checklist (spec §18.2).

Known requirements from earlier milestones: serve the SPA `index.html` for `/admin/*` **and `/claim/*`** (invitation links, see [`imports-and-invitations.md`](imports-and-invitations.md)); configure an email provider behind `EmailSender`; `MEMBIQ_PUBLIC_BASE_URL` must be the public https origin.
