#!/usr/bin/env bash
# All APKs, keys and SDK tools here are synthetic. No real signing or remote access.
set -euo pipefail
script=$(cd "$(dirname "$0")/../scripts" && pwd)/sign-owner-local.sh
w=$(mktemp -d); trap 'rm -rf "$w"' EXIT
export HOME="$w/home" ANDROID_SDK_ROOT="$w/sdk" PATH="$w/bin:$PATH"
mkdir -p "$HOME/.bf-revived-sync-signing" "$ANDROID_SDK_ROOT/build-tools/34.0.0/lib" "$w/bin" "$w/input"
keydir="$HOME/.bf-revived-sync-signing"; touch "$keydir/owner.p12" "$ANDROID_SDK_ROOT/build-tools/34.0.0/lib/apksigner.jar"
export PIN=$(printf '%064d' 1) SHA1=$(printf '%040d' 2) PACKAGE="package: name='com.hmoobgod.bfrevivedsync' versionCode='26'"
printf '%s\n' "$PIN" > "$keydir/certificate.sha256"
bt="$ANDROID_SDK_ROOT/build-tools/34.0.0"
cat > "$bt/aapt" <<'MOCK'
#!/bin/bash
if [[ ${BAD_PACKAGE:-} == 1 ]]; then echo "package: name='other' versionCode='26'"; else echo "$PACKAGE"; fi
MOCK
cat > "$bt/zipalign" <<'MOCK'
#!/bin/bash
if [[ $1 == -f ]]; then cp "$3" "$4"; else [[ ${BAD_ALIGN:-} != 1 ]]; fi
MOCK
cat > "$w/bin/java" <<'MOCK'
#!/bin/bash
shift 2
case $1 in
 sign) [[ ${SIGN_FAIL:-} != 1 ]] || exit 1; while [[ $1 != --out ]]; do shift; done; printf signed > "$2";;
 verify) if [[ $2 != --verbose ]]; then [[ ${ALREADY_SIGNED:-} == 1 ]]; exit; fi
 [[ ${VERIFY_FAIL:-} != 1 ]] || exit 1
 echo "Signer #1 certificate SHA-256 digest: ${ACTUAL_PIN:-$PIN}"
 echo "Signer #1 certificate SHA-1 digest: ${ACTUAL_SHA1:-$SHA1}"
 if [[ ${MULTI:-} == 1 ]]; then echo "Signer #2 certificate SHA-256 digest: $PIN"; fi;;
 *) exit 1;;
esac
exit 0
MOCK
chmod +x "$bt/aapt" "$bt/zipalign" "$w/bin/java"
commit=$(printf '%040d' 3); apk="$w/input/BF-Revived-Sync-UNSIGNED.apk"; printf unsigned > "$apk"; sha=$(sha256sum "$apk"|awk '{print $1}')
printf '%s\n' "$commit" > "$w/input/SOURCE_COMMIT.txt"; printf '%s  BF-Revived-Sync-UNSIGNED.apk\n' "$sha" > "$w/input/SHA256SUMS.txt"; printf '%s\n' "$PACKAGE" > "$w/input/PACKAGE.txt"
n=0; check(){ "$@"; n=$((n+1)); }; run(){ bash "$script" "$w/input" "$commit" "$sha" "$w/output"; }; reject(){ if run >/dev/null 2>&1; then echo 'unexpected success'; exit 1; fi; [[ ! -e $w/output ]]; n=$((n+1)); }
run >/dev/null; check test -f "$w/output/BF-Revived-Sync-SIGNED.apk"; check grep -q "CERT_SHA256=$PIN" "$w/output/PUBLIC-SIGNING-RECEIPT.txt"; check test ! -e "$w/output/aligned.apk"
if run >/dev/null 2>&1; then exit 1; fi; check test -f "$w/output/BF-Revived-Sync-SIGNED.apk"; rm -r "$w/output"
for v in BAD_PACKAGE ALREADY_SIGNED SIGN_FAIL VERIFY_FAIL BAD_ALIGN MULTI; do export "$v=1"; reject; unset "$v"; done
export ACTUAL_PIN=$(printf '%064d' 9); reject; unset ACTUAL_PIN
export ACTUAL_SHA1=bad; reject; unset ACTUAL_SHA1
printf tampered >> "$apk"; reject; printf unsigned > "$apk"
printf wrong > "$w/input/SOURCE_COMMIT.txt"; reject; printf '%s\n' "$commit" > "$w/input/SOURCE_COMMIT.txt"
printf wrong > "$w/input/SHA256SUMS.txt"; reject; printf '%s  BF-Revived-Sync-UNSIGNED.apk\n' "$sha" > "$w/input/SHA256SUMS.txt"
printf wrong > "$w/input/PACKAGE.txt"; reject; printf '%s\n' "$PACKAGE" > "$w/input/PACKAGE.txt"
rm "$keydir/certificate.sha256"; reject
printf '%s/%s mocked owner-local signing checks PASS\n' "$n" "$n"
