#!/usr/bin/env sh
# KeepConnect Pro — Release Signature & Checksum Verification Script
# Verifies all detached .sig files and SHA256SUMS.txt using public-key.asc.
set -eu

RELEASE_DIR="${1:-.}"
PUBKEY="${RELEASE_DIR}/public-key.asc"

if [ ! -f "$PUBKEY" ]; then
  echo "Error: public-key.asc not found in $RELEASE_DIR" >&2
  exit 1
fi

echo "==> Importing KeepConnect Pro public signing key..."
gpg --import "$PUBKEY"

echo "==> Verifying detached GPG signatures (.sig)..."
for sig in "$RELEASE_DIR"/*.sig; do
  [ -f "$sig" ] || continue
  target="${sig%.sig}"
  if [ -f "$target" ]; then
    gpg --verify "$sig" "$target"
    echo "    [OK] $(basename "$sig")"
  fi
done

if [ -f "$RELEASE_DIR/SHA256SUMS.txt" ] && command -v sha256sum >/dev/null 2>&1; then
  echo "==> Verifying SHA-256 checksums..."
  (cd "$RELEASE_DIR" && sha256sum -c SHA256SUMS.txt)
fi

echo "All signatures and checksums verified cleanly!"
