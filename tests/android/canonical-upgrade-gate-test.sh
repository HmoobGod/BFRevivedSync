#!/usr/bin/env bash
# Host-only mock of SDK inspection commands. No APK signing, emulator, or network.
set -euo pipefail
[[ $# == 1 ]] || { echo 'Usage: canonical-upgrade-gate-test.sh CI96_EXTRACTED_ARTIFACT_DIRECTORY'; exit 2; }
root=$(cd "$(dirname "$0")/../.." && pwd)
fixture=$(cd "$1" && pwd)
w=$(mktemp -d); trap 'rm -rf "$w"' EXIT
cd "$w"
mkdir -p upgrade-baseline app/build/outputs/apk/release sdk/build-tools/34.0.0
cp "$fixture"/{app-release-unsigned.apk,source-commit.txt,source-tree.txt} upgrade-baseline/
printf 'mock candidate' > app/build/outputs/apk/release/app-release-unsigned.apk
export ANDROID_HOME="$w/sdk" CI=true GITHUB_ACTIONS=true
bt="$ANDROID_HOME/build-tools/34.0.0"
cat > "$bt/aapt" <<'MOCK'
#!/usr/bin/env bash
set -euo pipefail
version=100; [[ $3 != upgrade-baseline/* ]] || version=95
if [[ $2 == badging ]]; then
 p=com.hmoobgod.bfrevivedsync
 [[ ${FAULT:-} != package || $version == 95 ]] || p=wrong.package
 [[ ${FAULT:-} != version || $version == 95 ]] || version=95
 echo "package: name='$p' versionCode='$version' versionName='fixture'"
 if [[ ${FAULT:-} != launcher ]]; then echo "launchable-activity: name='com.hmoobgod.bfrevivedsync.MainActivity'"; fi
 if [[ ${FAULT:-} == debug ]]; then echo application-debuggable; fi
else
 if [[ ${FAULT:-} == capture ]]; then echo com.hmoobgod.bfrevivedsync.CaptureOnlyActivity; else echo canonical; fi
fi
MOCK
cat > "$bt/apksigner" <<'MOCK'
#!/usr/bin/env bash
[[ ${FAULT:-} == signed ]]
MOCK
chmod +x "$bt"/*
run(){ bash "$root/tests/android/canonical-upgrade.sh" check >/dev/null 2>&1; }
reject(){ if run; then echo 'Unexpected gate acceptance' >&2; exit 1; fi; }
run
n=1
for f in package version launcher debug capture signed; do export FAULT=$f; reject; n=$((n+1)); done
unset FAULT
export CI=false; reject; n=$((n+1)); export CI=true
printf wrong > upgrade-baseline/source-commit.txt; reject; n=$((n+1)); cp "$fixture/source-commit.txt" upgrade-baseline/
printf wrong > upgrade-baseline/source-tree.txt; reject; n=$((n+1)); cp "$fixture/source-tree.txt" upgrade-baseline/
printf altered >> upgrade-baseline/app-release-unsigned.apk; reject; n=$((n+1))
printf '%d/%d mocked canonical upgrade-input gates PASS\n' "$n" "$n"
