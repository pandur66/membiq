# Real-device QR test (plan D11, ADR 0011)

**Question to answer:** when a phone camera opens `https://<host>/v#<token>`, does the browser keep the `#token` fragment, so the page shows
*Associado válido* instead of *Cartão inválido*? This is **not verified yet**. Use development data only (fake passes, synthetic members).

## 1. Prepare

1. The phone must reach the app over **HTTPS**. Plain `http://<lan-ip>` is likely to fail: the session and CSRF cookies are `Secure`, so the
   page cannot post the token. Use an HTTPS tunnel or an HTTPS reverse proxy to the Vite dev server (port 5173, which proxies `/api` to the backend).
   Vite 8 rejects unknown hostnames: add the tunnel host with `__VITE_ADDITIONAL_SERVER_ALLOWED_HOSTS=<tunnel-host>` or `server.allowedHosts`
   (check the Vite docs for your version).
2. Start the backend with the QR pointing at that public origin and the fake wallet writing files:

   ```bash
   export MEMBIQ_PUBLIC_BASE_URL=https://<tunnel-host>          # no trailing slash
   export MEMBIQ_WALLET_FAKE_OUTPUT_DIR=/tmp/membiq-wallet
   export MEMBIQ_MAIL_FAKE_OUTBOX_DIR=/tmp/membiq-mail
   export MEMBIQ_MFA_REQUIRED=false                              # local test only
   # plus a separate database and the bootstrap owner variables (README)
   (cd backend && ./mvnw spring-boot:run)
   (cd frontend && npm run dev -- --host)
   ```
3. In the browser (on the laptop, through the tunnel host): create a member with an email, send the invitation, open the link from
   `/tmp/membiq-mail/*.txt`, and press **Apple Wallet** and **Google Wallet** on the claim page.
4. Generate the QR images:

   ```bash
   scripts/dev/wallet-qr.sh            # reads /tmp/membiq-wallet, writes /tmp/membiq-qr/*.png
   ```
   The first run installs `segno` (pure-Python QR library) into `~/.cache/membiq-qr-venv`. Open a PNG full-screen on the laptop, or print it.
   Each token is a bearer credential: do not post screenshots of QRs anywhere, even for test data.

## 2. Scan matrix

For each device/app, scan the QR and note what the page shows. Repeat for a **suspended** member (suspend in the admin UI, scan again) and
for a **reissued** card (old QR must show *Cartão revogado*).

| Device / OS version | Scanner | Opens in | Result for valid card | URL fragment kept? | Notes |
| --- | --- | --- | --- | --- | --- |
| iPhone / iOS __ | Camera app | Safari | | | |
| iPhone / iOS __ | Camera app, default browser changed | | | | |
| Android / __ | Camera app | | | | |
| Android / __ | Google Lens | Chrome | | | |
| Android / __ | Camera app, Samsung/other browser | | | | |

**Pass:** *Associado válido* (name, `•••NNN`, date). **Fail:** *Cartão inválido* for a card that is valid in the admin UI means the scanner
or in-app browser dropped the fragment.

## 3. Also check on the phone

- The page is readable outdoors (contrast, large status icon + text, not colour alone) and needs no scrolling at 360 px width.
- After the scan the address bar shows `/v` without the token, and Back does not bring the token back.
- Scanning a second QR while the first result is still open validates the new one.
- Airplane mode: a clear error, not a false *valid*.

## 4. Record the result

Fill in the table above (device, OS/app versions, outcome) in the M4 PR description and update the "Open points" in
[ADR 0011](../architecture/decisions/0011-passes-validation-and-expiry-job.md). If any common scanner strips the fragment, stop and revisit D11
(fallback options: a short opaque path token with a one-time scan page, or a POST-only confirmation step) **before** building the real wallets.

Clean-up: delete the test database, `/tmp/membiq-wallet`, `/tmp/membiq-mail`, `/tmp/membiq-qr` and stop the tunnel.
