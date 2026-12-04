# Passes, QR validation and the expiry job (Milestone 3)

Decisions: [ADR 0011](../architecture/decisions/0011-passes-validation-and-expiry-job.md), [ADR 0006](../architecture/decisions/0006-qr-validation-and-validity.md).

**Wallets are simulated.** M3 ships the pass domain and a `FakeWalletProvider`. Nothing is added to a real Apple Wallet or Google Wallet; real
integrations are M4 (Google) and M5 (Apple) and need a real-device test. In `prod` the `DisabledWalletProvider` refuses
(`WALLET_PROVIDER_NOT_CONFIGURED`), so the claim page answers "carteira indisponível" instead of pretending.

## Settings

| Property / variable | Default | Purpose |
| --- | --- | --- |
| `MEMBIQ_PUBLIC_BASE_URL` | `http://localhost:5173` | Origin in the QR payload `<origin>/v#<token>` (https in prod) |
| `membiq.wallet.fake.output-dir` / `MEMBIQ_WALLET_FAKE_OUTPUT_DIR` | unset | Dev only: writes one file per fake pass (state and QR URL) so a manual run can read the QR |
| `membiq.scheduling.enabled` | true | Disables the expiry/sync job (tests call `PassLifecycle.runOnce()`) |

## Operating

- **Card state and history:** member detail → *Cartão digital* (passes with status, last validation, validation history, no client data).
- **Revoke:** QR stops validating at once; no new card is issued. **Reissue:** revokes, then queues a new invitation; the new pass exists only after the member
  opens that link. A reissued/revoked QR answers "Cartão revogado".
- **Expiry job:** every 15 minutes. Expires `ACTIVE` members past `valid_until` (organisation time zone), records an event with no actor and the audit entry
  `MEMBER_EXPIRED_BY_SYSTEM`, then mirrors status in the wallets. Validation does not wait for it.
- **Provider errors** are shown on the pass (`providerErrorCode`) and retried by the job; a revocation is never blocked by the provider.
- Logs contain ids and error codes only, never tokens or QR payloads.

## Public validation

`POST /api/v1/public/validation {"token": "…"}` → `{valid, displayStatus, memberDisplayName, membershipNumberDisplay, validUntil, checkedAt}`;
name, number and date only when valid. `no-store`, `noindex`, 120 requests/minute/client address (in memory, per instance). Unknown tokens answer
the same 200 shape (`CARD_INVALID`). The QR URL is `<origin>/v#<token>`: the SPA page `/v` (outside `/admin`) reads the fragment and POSTs it.

## Manual checks still required

- **D11 real-device test (not done):** scan the QR with iOS Camera and Android Camera/Lens and confirm the `#token` fragment survives.
- Hosting: `/v` (exactly) and `/claim/*` must serve the SPA `index.html` ([`deployment.md`](deployment.md)).
