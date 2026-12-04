# Transactional email — setup checklist

Provider **not chosen** (select after cost, EU processing and deliverability review — spec §23). Needed by Milestone 2.

- [ ] Provider selected; data processing terms and subprocessors reviewed.
- [ ] Sender domain verified under `layerone.pt` or an agreed subdomain; **SPF, DKIM, DMARC** configured.
- [ ] Sender display name and reply-to agreed with the organisation.
- [ ] API credentials stored in the secret manager; separate staging/production credentials.
- [ ] Delivery attempts and provider message IDs recorded; full invitation URLs and tokens never logged.

Development uses a fake email provider (no real sends). Since M2 the application has the outbox, retry and delivery-history
machinery and the `EmailSender` contract (provider message id, transient/permanent errors, idempotency key); the provider adapter itself is
still to be written once the provider is chosen. See [`../operations/imports-and-invitations.md`](../operations/imports-and-invitations.md).
