# ADR 0011 — Pass domain, validation credentials, public validation and the expiry job (Milestone 3)

Status: Accepted for implementation (2026-12-04); the **proposals** marked below need product-owner confirmation · Plan: D9, D11, D12, D13, D18 · Builds on ADR 0006, ADR 0010

## Decisions

1. **Tables (V7).** `digital_pass` (provider `APPLE`/`GOOGLE`, `integration` says what is behind it: `FAKE` today), `validation_credential`
   (SHA-256 of a 256-bit token, `ACTIVE`/`REVOKED`/`EXPIRED`, at most one ACTIVE per pass), `validation_event` (result, pass, credential;
   **no IP, user agent or token**). Composite foreign keys keep every row inside one organisation. A partial unique index allows at most one
   live pass (`PENDING`/`ACTIVE`/`EXPIRED`) per member and wallet, so a double click or two concurrent claims cannot create two.
2. **The QR holds only `https://<host>/v#<256-bit base64url token>`** (D11). A test asserts the payload has no name, number, email, member,
   organisation or pass identifier. The page `/v` reads the fragment, clears it from the address bar and POSTs `{token}` to
   `POST /api/v1/public/validation` (body, never path: spec §9.6 `/{token}` form is not used, same deviation as ADR 0010 for claims).
3. **Validity is evaluated on every scan** (D13) by one rule, `MembershipValidity`: member `ACTIVE`, organisation `ACTIVE`, `valid_from` not in the
   future, `valid_until` not in the past, with dates read in the **organisation's time zone** and `valid_until` as the last valid day (inclusive).
   A member still `ACTIVE` in the database but past `valid_until` is invalid immediately; the job only catches the stored status up.
4. **Presentation states (D18) and mapping.** `MEMBER_VALID` "Associado válido", `MEMBERSHIP_INACTIVE` "Associação inativa" (suspended, terminated,
   expired, outside the validity dates, organisation suspended: spec §4.4's separate "Cartão expirado" is merged here, as D18 lists four states),
   `CARD_REVOKED` "Cartão revogado" (revoked credential or pass; checked first), `CARD_INVALID` "Cartão inválido" (unknown token, expired credential,
   pass never issued/in error). The invalid reason shown is the coarsest that D18 allows.
5. **Response privacy.** Name, masked number (`•••142`) and `validUntil` are returned **only when valid**: for revoked/inactive cards a partner
   learns nothing about the person. (Narrower than the prototype, which could show them; proposal below.) An unknown token gets the same HTTP 200
   and shape as other invalid results and records no event (there is no organisation to attach it to). Responses carry `Cache-Control: no-store`,
   `X-Robots-Tag: noindex, nofollow` and the global `Referrer-Policy: no-referrer`; the SPA also has `<meta name="robots" content="noindex">`.
   There is no search, listing or lookup-by-number endpoint.
6. **Rate limit before any lookup.** 120 requests per client address per minute, in memory (D14/ADR 0005), checked before hashing or the database.
   Tokens are 256-bit, so this protects load, not secrecy. `request.getRemoteAddr()` is used; **trusted `X-Forwarded-For` handling belongs to M7**
   (behind a proxy every client currently shares the proxy's address).
7. **Wallet provider boundary.** `WalletProvider` (issue / addLink / sync) with `FakeWalletProvider` (non-prod, explicit, in memory, optional
   `membiq.wallet.fake.output-dir`) and `DisabledWalletProvider` (prod: fails permanently with `WALLET_PROVIDER_NOT_CONFIGURED`). **The fake is not
   Apple or Google Wallet** and the claim page and admin card section say so. Real providers are M4/M5 and are not done before a real-device test.
8. **Claim page (D9).** `POST /api/v1/public/claims/wallet-link {provider}` uses the claim-session cookie (organisation and member come from the session
   record). It creates or retrieves the pass **idempotently**: a repeated call returns the link of the same pass (retry of a failed download) and
   both wallets can be added in one visit. A provider failure is committed as an `ERROR` pass without a usable credential and answered `502`, so
   the next attempt starts cleanly. The raw token is never in the response.
9. **Reissue = revoke + new pass (immutable identity).** `POST /admin/members/{id}/passes/revoke` revokes live passes and credentials in the same
   transaction (the QR stops at once; the provider is told best-effort, and a provider error is recorded on the pass but never blocks the revocation).
   `POST .../passes/reissue` does the same and then queues a normal invitation through the outbox; the **new pass and QR are created when the member
   opens the new link**, because the raw token is not stored and so cannot be pre-built into a pass. Both actions also **end the member's open claim
   sessions** in the same transaction, so a forwarded invitation link whose session is still open cannot mint a new card after a revocation.
   **"Rotating" credentials in M3 means reissue** (new pass, new credential, old one revoked). The schema already allows several credentials per pass
   with one ACTIVE, but rotating the credential on the *same* pass needs a provider barcode update, so it is deferred to M4/M5 (proposal, with the retry question below).
10. **Expiry/sync job (D13).** `PassLifecycle.runOnce()` (every 15 min via `MaintenanceTasks`, disabled with `membiq.scheduling.enabled=false`) first expires
    `ACTIVE` members whose `valid_until` is before today in their organisation's zone (one `UPDATE … RETURNING`, a `membership_event` and an audit entry with
    no actor), then mirrors member status in the wallets: `ACTIVE` passes of expired/terminated members become `EXPIRED`, `EXPIRED` passes of reinstated
    members return to `ACTIVE`; `SUSPENDED` is reversible and left alone. Rows are locked with `SKIP LOCKED`. The job calls the provider directly and records
    a provider error for the next run; **the outbox is not used** (it would need a new job type and a widened V6 constraint; reconsider with real providers in M4/M5,
    where retries and rate limits matter). Reinstating an expired member without moving `valid_until` is re-expired by the next run (documented behaviour).

## Open points / proposals needing confirmation

- **Retrying a download with a real provider.** With hash-only storage the raw token is unavailable after creation. The fake returns the existing link; a real
  Apple pass (M5) must be *rebuilt* on retry and contains the token. Options: (a) rotate the credential on rebuild (a failed download that actually installed
  would then show an invalid QR), (b) store the token encrypted like `SecretCipher` (contradicts spec §8.1 "store only a hash"), (c) derive the token
  with an HMAC over the credential id and a per-organisation secret (no token storage, retry reproduces the same QR). **Recommendation: (c); decide before M4.**
- **Partner-visible data.** Spec §4.4/§23 Q6: the organisation decides whether the name is shown. M3 always shows name + masked number for valid cards only;
  a per-organisation switch is not built.
- **Event retention.** `validation_event` rows are kept until a retention period exists ([`privacy-and-retention.md`](../../operations/privacy-and-retention.md)).
- **Unknown tokens are not logged as events** (no organisation); abuse detection beyond the rate limit is out of scope.
- **Real-device test of the QR fragment (D11) is NOT done.** iOS Camera and Android Camera/Lens must be shown to keep `#token` when opening `/v#…`. Manual step for M4/M5 devices.
- **D12 unchanged:** a screenshot of a static QR can be replayed; mitigation is server-side status on every scan and the partner's visual name check.

## Consequences

- Revocation, suspension and expiry take effect on the next scan with no dependency on the wallet or the job.
- `/v` and `/claim/*` need SPA fallback in production (M7) together with `Referrer-Policy: no-referrer` and no third-party assets.
