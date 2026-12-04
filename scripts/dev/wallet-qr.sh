#!/usr/bin/env bash
# Turns the QR payloads written by FakeWalletProvider into PNG/SVG images for the real-device fragment test (ADR 0011, plan D11).
#
# Usage: scripts/dev/wallet-qr.sh [wallet-dir] [out-dir]
#   wallet-dir  where the backend writes fake passes (default: $MEMBIQ_WALLET_FAKE_OUTPUT_DIR or /tmp/membiq-wallet)
#   out-dir     where images go (default: /tmp/membiq-qr)
#
# Test data only: the payloads are fake-pass tokens from a development database. The QR is generated locally; the only network
# access is a one-time `pip install segno` (a small pure-Python QR library) into ~/.cache/membiq-qr-venv, outside the repo.
# Needs python3-venv (Debian/Ubuntu: `sudo apt install python3-venv`). Set MEMBIQ_QR_PYTHON to a Python that already has `segno`
# to skip the venv and the install.
set -euo pipefail

wallet_dir="${1:-${MEMBIQ_WALLET_FAKE_OUTPUT_DIR:-/tmp/membiq-wallet}}"
out_dir="${2:-/tmp/membiq-qr}"
venv="$HOME/.cache/membiq-qr-venv"

if [ ! -d "$wallet_dir" ] || ! ls "$wallet_dir"/*.txt >/dev/null 2>&1; then
  echo "No fake passes in $wallet_dir. Start the backend with MEMBIQ_WALLET_FAKE_OUTPUT_DIR set and add a card on the claim page." >&2
  exit 1
fi

python="${MEMBIQ_QR_PYTHON:-}"
if [ -z "$python" ]; then
  if [ ! -x "$venv/bin/python" ]; then
    rm -rf "$venv"
    python3 -m venv "$venv"
    "$venv/bin/pip" install --quiet segno
  fi
  python="$venv/bin/python"
fi
mkdir -p "$out_dir"

"$python" -I - "$wallet_dir" "$out_dir" <<'PY'
import pathlib, sys
import segno

wallet_dir, out_dir = map(pathlib.Path, sys.argv[1:3])
count = 0
for path in sorted(wallet_dir.glob("*.txt"), key=lambda p: p.stat().st_mtime):
    fields = dict(line.split("=", 1) for line in path.read_text().splitlines() if "=" in line)
    url = fields.get("qr", "")
    if fields.get("state") != "ACTIVE" or "/v#" not in url:
        continue
    qr = segno.make(url, micro=False)
    base = out_dir / path.stem
    qr.save(f"{base}.png", scale=10, border=4)
    qr.save(f"{base}.svg", scale=10, border=4)
    print(f"{fields.get('wallet', '?'):7} {url.split('/v#')[0]}/v#...  ->  {base}.png")
    count += 1
if count == 0:
    sys.exit("No ACTIVE fake passes found (revoked/expired passes are skipped).")
PY
echo "Open the PNG on a screen (or print it) and scan it with the phone camera. See docs/operations/qr-device-test.md."
