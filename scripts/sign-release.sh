#!/usr/bin/env bash
# Owner key only. Run without xtrace. Key bytes and passphrases must be CI secrets.
set +x
set -euo pipefail
: "${BF_SIGNING_KEY_B64:?Missing owner signing key secret}"
: "${BF_SIGNING_STORE_PASSWORD:?Missing owner store password secret}"
: "${BF_SIGNING_KEY_PASSWORD:?Missing owner key password secret}"
: "${BF_SIGNING_ALIAS:?Missing owner key alias secret}"
: "${BF_SIGNING_CERT_SHA256:?Missing pinned certificate SHA256}"
: "${ANDROID_HOME:?Missing Android SDK}"
[[ $# == 2 ]] || { echo 'Usage: sign-release.sh unsigned.apk signed.apk' >&2; exit 2; }
input=$1; output=$2
[[ -f "$input" && ! -e "$output" ]] || { echo 'Input missing or output exists' >&2; exit 2; }
expected=$(printf '%s' "$BF_SIGNING_CERT_SHA256" | tr -d ':[:space:]' | tr '[:upper:]' '[:lower:]')
[[ "$expected" =~ ^[0-9a-f]{64}$ ]] || { echo 'Invalid pinned certificate fingerprint' >&2; exit 2; }
SDK_TOOLS="$ANDROID_HOME/build-tools/34.0.0"
umask 077
work=$(mktemp -d)
trap 'rm -rf -- "$work"' EXIT
printf '%s' "$BF_SIGNING_KEY_B64" | base64 --decode > "$work/owner.keystore"
[[ -s "$work/owner.keystore" ]]
# Re-align an unsigned APK; only sign the aligned output.
"$SDK_TOOLS/zipalign" -f 4 "$input" "$work/aligned.apk"
"$SDK_TOOLS/apksigner" sign --ks "$work/owner.keystore" --ks-key-alias "$BF_SIGNING_ALIAS" --ks-pass env:BF_SIGNING_STORE_PASSWORD --key-pass env:BF_SIGNING_KEY_PASSWORD --out "$work/signed.apk" "$work/aligned.apk"
receipt=$("$SDK_TOOLS/apksigner" verify --verbose --print-certs "$work/signed.apk")
mapfile -t signers < <(printf '%s\n' "$receipt" | sed -nE 's/^Signer #[0-9]+ certificate SHA-256 digest: ([0-9A-Fa-f]{64})$/\1/p' | tr '[:upper:]' '[:lower:]')
[[ ${#signers[@]} == 1 && "${signers[0]}" == "$expected" ]] || { echo 'Certificate fingerprint mismatch; refusing output' >&2; exit 1; }
"$SDK_TOOLS/zipalign" -c 4 "$work/signed.apk"
mkdir -p -- "$(dirname -- "$output")"
cp -- "$work/signed.apk" "$output"
printf '%s\n' "$receipt"
sha256sum "$output"
