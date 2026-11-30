#!/usr/bin/env bash
# Owner-local only. Never uploads, installs, or creates a signing key.
set +x
set -euo pipefail
umask 077
fail(){ printf 'STOP: %s\n' "$1" >&2; exit 1; }
[[ $# == 4 ]] || fail 'Usage: bash sign-owner-local.sh ARTIFACT_DIR REVIEWED_COMMIT EXPECTED_APK_SHA256 NEW_OUTPUT_DIR'
artifact=$1; commit=$2; expected=$3; output=$4
[[ $commit =~ ^[0-9a-f]{40}$ && $expected =~ ^[0-9a-f]{64}$ ]] || fail 'Provide exact reviewed commit and independently verified APK hash.'
keydir="$HOME/.bf-revived-sync-signing"; key="$keydir/owner.p12"; pinfile="$keydir/certificate.sha256"
[[ -f $key && -f $pinfile && ! -L $keydir && ! -L $key && ! -L $pinfile ]] || fail 'Original key and certificate pin required. Use owner-signing-setup.sh; never replace an existing key.'
pin=$(cat "$pinfile"); [[ $pin =~ ^[0-9a-f]{64}$ ]] || fail 'Invalid certificate pin.'
apk="$artifact/BF-Revived-Sync-UNSIGNED.apk"
[[ -f $apk && -f $artifact/SOURCE_COMMIT.txt && -f $artifact/SHA256SUMS.txt && -f $artifact/PACKAGE.txt ]] || fail 'Incomplete unsigned artifact.'
[[ $(tr -d '\r' < "$artifact/SOURCE_COMMIT.txt") == "$commit" ]] || fail 'Source commit mismatch.'
[[ $(tr -d '\r' < "$artifact/SHA256SUMS.txt") == "$expected  BF-Revived-Sync-UNSIGNED.apk" ]] || fail 'APK receipt mismatch.'
[[ $(sha256sum "$apk" | awk '{print $1}') == "$expected" ]] || fail 'APK hash mismatch.'
sdk=${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}
if [[ -z $sdk && -n ${LOCALAPPDATA:-} ]]; then
  sdk="$LOCALAPPDATA/Android/Sdk"
  if command -v cygpath >/dev/null; then sdk=$(cygpath -u "$sdk"); fi
fi
bt="$sdk/build-tools/34.0.0"
[[ -n $sdk && -f $bt/lib/apksigner.jar ]] || fail 'Install Android SDK Build-Tools 34.0.0 (Android Studio SDK Manager).'
aapt="$bt/aapt"; align="$bt/zipalign"
[[ -x $aapt ]] || aapt="$bt/aapt.exe"
[[ -x $align ]] || align="$bt/zipalign.exe"
[[ -x $aapt && -x $align ]] || fail 'Missing aapt or zipalign.'
command -v java >/dev/null || fail 'Install JDK 17.'
signer(){ java -jar "$bt/lib/apksigner.jar" "$@"; }
package(){ "$aapt" dump badging "$1" | tr -d '\r' | awk '/^package:/{print; n++} END{if(n!=1)exit 1}'; }
original=$(package "$apk") || fail 'Cannot inspect unsigned package.'
[[ $original == "package: name='com.hmoobgod.bfrevivedsync' "* ]] || fail 'Not the canonical package.'
[[ $original == "$(tr -d '\r' < "$artifact/PACKAGE.txt")" ]] || fail 'Package receipt mismatch.'
if signer verify "$apk" >/dev/null 2>&1; then fail 'Expected unsigned signing input, not an already signed APK.'; fi
# Exclusive directory creation prevents overwriting any existing release.
mkdir -- "$output" || fail 'Output directory must not exist.'
complete=0
cleanup(){ if [[ $complete == 0 ]]; then rm -f -- "$output/aligned.apk" "$output/BF-Revived-Sync-SIGNED.apk" "$output/PUBLIC-SIGNING-RECEIPT.txt"; rmdir -- "$output" 2>/dev/null || true; fi; }
trap cleanup EXIT
"$align" -f 4 "$apk" "$output/aligned.apk"
# Password entered directly at Android apksigner's interactive prompt.
signer sign --ks "$key" --ks-key-alias bf-revived-sync --out "$output/BF-Revived-Sync-SIGNED.apk" "$output/aligned.apk"
signed="$output/BF-Revived-Sync-SIGNED.apk"
report=$(signer verify --verbose --print-certs "$signed" | tr -d '\r') || fail 'Signature verification failed.'
[[ $(printf '%s\n' "$report" | grep -c '^Signer #[0-9][0-9]* certificate SHA-256 digest: ' || true) == 1 ]] || fail 'Expected exactly one certificate fingerprint.'
actual=$(printf '%s\n' "$report" | sed -n 's/^Signer #1 certificate SHA-256 digest: //p' | tr '[:upper:]' '[:lower:]')
[[ $actual == "$pin" ]] || fail 'Signing certificate pin mismatch.'
sha1=$(printf '%s\n' "$report" | sed -n 's/^Signer #1 certificate SHA-1 digest: //p' | tr '[:upper:]' '[:lower:]')
[[ $sha1 =~ ^[0-9a-f]{40}$ ]] || fail 'Invalid public SHA-1.'
"$align" -c 4 "$signed"
[[ $(package "$signed") == "$original" ]] || fail 'Signed package/version changed.'
{
 printf 'SOURCE_COMMIT=%s\nUNSIGNED_SHA256=%s\nSIGNED_SHA256=%s\n' "$commit" "$expected" "$(sha256sum "$signed" | awk '{print $1}')"
 printf 'PACKAGE=com.hmoobgod.bfrevivedsync\nCERT_SHA256=%s\nCERT_SHA1=%s\n' "$actual" "$(printf '%s' "$sha1" | sed 's/../&:/g;s/:$//' | tr '[:lower:]' '[:upper:]')"
} > "$output/PUBLIC-SIGNING-RECEIPT.txt"
rm -- "$output/aligned.apk"
complete=1
cat "$output/PUBLIC-SIGNING-RECEIPT.txt"
printf 'Verified signed APK saved in %s. Keep your existing diagnostic app installed.\n' "$output"
