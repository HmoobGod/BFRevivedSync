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
toolchain=${BF_SIGN_TOOLCHAIN:-sdk}
case "$toolchain" in
 termux)
  command -v apksigner >/dev/null && command -v aapt >/dev/null && command -v zipalign >/dev/null || fail 'Install Termux packages: pkg install apksigner aapt zipalign'
  aapt=$(command -v aapt); align=$(command -v zipalign)
  signer(){ apksigner "$@"; }
  signer_help=$(signer sign --help 2>&1) || fail 'Android SDK apksigner sign command unavailable.'
  [[ $signer_help == *--ks-key-alias* && $signer_help == *--v2-signing-enabled* ]] || fail 'Modern Android SDK apksigner required; do not use legacy JAR-only signing.'
  ;;
 sdk)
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
  ;;
 *) fail 'Unsupported signing toolchain.';;
esac
package(){ "$aapt" dump badging "$1" | tr -d '\r' | awk '/^package:/{print; n++} END{if(n!=1)exit 1}'; }
original=$(package "$apk") || fail 'Cannot inspect unsigned package.'
[[ $original == "package: name='com.hmoobgod.bfrevivedsync' "* ]] || fail 'Not the canonical package.'
receipt=$(tr -d '\r' < "$artifact/PACKAGE.txt")
# Termux aapt may include a different set of trailing build metadata fields.
identity(){ printf '%s\n' "$1" | sed -nE "s/^(package: name='[^']+' versionCode='[0-9]+' versionName='[^']+').*$/\1/p"; }
if [[ $toolchain == termux ]]; then
 [[ -n $(identity "$original") && $(identity "$original") == "$(identity "$receipt")" ]] || fail 'Package/version receipt mismatch.'
else
 [[ $original == "$receipt" ]] || fail 'Package receipt mismatch.'
fi
if signer verify "$apk" >/dev/null 2>&1; then fail 'Expected unsigned signing input, not an already signed APK.'; fi
# Exclusive directory creation prevents overwriting any existing release.
mkdir -- "$output" || fail 'Output directory must not exist.'
complete=0
cleanup(){ if [[ $complete == 0 ]]; then rm -f -- "$output/aligned.apk" "$output/BF-Revived-Sync-SIGNED.apk" "$output/PUBLIC-SIGNING-RECEIPT.txt"; rmdir -- "$output" 2>/dev/null || true; fi; }
trap cleanup EXIT
"$align" -f 4 "$apk" "$output/aligned.apk"
# Password entered directly at Android apksigner's interactive prompt.
sign_args=()
[[ $toolchain != termux ]] || sign_args+=(--v2-signing-enabled true)
signer sign "${sign_args[@]}" --ks "$key" --ks-key-alias bf-revived-sync --out "$output/BF-Revived-Sync-SIGNED.apk" "$output/aligned.apk"
signed="$output/BF-Revived-Sync-SIGNED.apk"
report=$(signer verify --verbose --print-certs "$signed" | tr -d '\r') || fail 'Signature verification failed.'
if [[ $toolchain == termux ]]; then
 printf '%s\n' "$report" | grep -Fqx 'Verified using v2 scheme (APK Signature Scheme v2): true' || fail 'APK Signature Scheme v2 verification required.'
fi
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
