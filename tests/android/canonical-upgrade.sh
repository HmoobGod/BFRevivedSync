#!/usr/bin/env bash
# CI-only canonical-package upgrade rehearsal. Never use an owner key or device.
set -euo pipefail
umask 077
[[ ${CI:-} == true && ${GITHUB_ACTIONS:-} == true ]] || { echo 'CI fixture only.' >&2; exit 1; }
[[ $# == 1 && ( $1 == check || $1 == exercise ) ]] || exit 2
package=com.hmoobgod.bfrevivedsync
activity="$package/com.hmoobgod.bfrevivedsync.MainActivity"
old=upgrade-baseline/app-release-unsigned.apk
new=app/build/outputs/apk/release/app-release-unsigned.apk
bt="${ANDROID_HOME:?}/build-tools/34.0.0"
evidence=android-evidence/canonical-upgrade
mkdir -p "$evidence"
# The predecessor is the exact accepted CI96 unsigned V95 fixture, not the owner APK.
[[ $(sha256sum "$old" | awk '{print $1}') == 238f2cd8a1a29ea4422f73edff0628a5cbc5c6adca990ad8d9804c294e6c047c ]]
[[ $(tr -d '\r\n' < upgrade-baseline/source-commit.txt) == c2202b0442dfbaebccf43e330b9ef0221fdae642 ]]
[[ $(tr -d '\r\n' < upgrade-baseline/source-tree.txt) == bd9f8c32416910d9d9d9f486d7564deda1636e77 ]]
check_input() {
    local file=$1 version=$2 label=$3
    "$bt/aapt" dump badging "$file" > "$evidence/$label-badging.txt"
    grep -Fq "package: name='$package' versionCode='$version' " "$evidence/$label-badging.txt"
    grep -Fq "launchable-activity: name='$package.MainActivity'" "$evidence/$label-badging.txt"
    if grep -q '^application-debuggable' "$evidence/$label-badging.txt"; then echo 'Debuggable canonical input' >&2; exit 1; fi
    "$bt/aapt" dump xmltree "$file" AndroidManifest.xml > "$evidence/$label-manifest.txt"
    if grep -Fq "$package.CaptureOnlyActivity" "$evidence/$label-manifest.txt"; then echo 'Unexpected capture-only activity' >&2; exit 1; fi
    if "$bt/apksigner" verify "$file" >/dev/null 2>&1; then echo 'Expected unsigned input' >&2; exit 1; fi
    sha256sum "$file" > "$evidence/$label-sha256.txt"
}
check_input "$old" 95 v95
check_input "$new" 102 v102
if [[ $1 == check ]]; then
    echo 'PASS unsigned canonical V95/V102 package, launcher and upgrade version checks' | tee "$evidence/input-check.txt"
    exit 0
fi
# This fails before touching a non-emulator; the firewall rejects all non-loopback
# application UID traffic. A canonical install must never already exist in this guest.
exec > >(tee "$evidence/upgrade.txt") 2>&1
bash tests/android/isolate-emulator.sh
[[ -z $(adb shell pm path "$package" | tr -d '\r') ]]
work=$(mktemp -d)
trap 'rm -rf -- "$work"' EXIT
# A unique ephemeral test certificate, never exported or used for a distributed APK.
keytool -genkeypair -noprompt -keystore "$work/test.p12" -storetype PKCS12 \
  -storepass fixture-only -keypass fixture-only -alias upgrade-fixture -keyalg RSA -keysize 2048 \
  -validity 1 -dname 'CN=Disposable CI Upgrade Fixture' >/dev/null 2>&1
sign_fixture() {
    local input=$1 label=$2
    "$bt/zipalign" -f 4 "$input" "$work/$label-aligned.apk"
    "$bt/apksigner" sign --ks "$work/test.p12" --ks-key-alias upgrade-fixture \
        --ks-pass pass:fixture-only --key-pass pass:fixture-only --out "$work/$label.apk" "$work/$label-aligned.apk"
    "$bt/apksigner" verify --verbose --print-certs "$work/$label.apk" > "$evidence/$label-fixture-signature.txt"
    grep -Fqx 'Verified using v2 scheme (APK Signature Scheme v2): true' "$evidence/$label-fixture-signature.txt"
    "$bt/zipalign" -c 4 "$work/$label.apk"
}
sign_fixture "$old" v95
sign_fixture "$new" v102
cert() { sed -n 's/^Signer #1 certificate SHA-256 digest: //p' "$evidence/$1-fixture-signature.txt"; }
[[ $(cert v95) =~ ^[0-9a-f]{64}$ && $(cert v95) == "$(cert v102)" ]]
adb install "$work/v95.apk"
adb shell am start -W -n "$activity"
python3 tests/android/canonical_upgrade_ui.py baseline
# This is a fictional app-private sentinel only; do not inspect or fabricate account state.
adb shell am force-stop "$package"
data="/data/user/0/$package"
uid=$(adb shell stat -c %u "$data" | tr -d '\r')
[[ $uid =~ ^[0-9]+$ && $uid -ge 10000 ]]
marker="$data/no_backup/bf-ci-upgrade-sentinel"
# Root belongs only to the isolated disposable emulator. The app never reads this file.
adb shell "mkdir -p '$data/no_backup' && printf 'synthetic-v95-upgrade-marker' > '$marker' && chown '$uid:$uid' '$marker' && chmod 600 '$marker'"
[[ $(adb shell cat "$marker" | tr -d '\r') == synthetic-v95-upgrade-marker ]]
adb install -r "$work/v102.apk"
[[ $(adb shell stat -c %u "$data" | tr -d '\r') == "$uid" ]]
[[ $(adb shell cat "$marker" | tr -d '\r') == synthetic-v95-upgrade-marker ]]
adb shell dumpsys package "$package" > "$evidence/installed-v102-package.txt"
grep -Eq 'versionCode=102([[:space:]]|$)' "$evidence/installed-v102-package.txt"
adb shell am start -W -n "$activity"
python3 tests/android/canonical_upgrade_ui.py candidate
# Preserve the original unsigned artifacts; only fixture logs enter CI evidence.
echo 'PASS canonical V95 to V102 in-place upgrade, same fixture cert and UID, private sentinel retained, offline UI launched'
