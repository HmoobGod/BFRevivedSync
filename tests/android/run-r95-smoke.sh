#!/usr/bin/env bash
set -euo pipefail

package=com.hmoobgod.bfrevivedsync.diagnostic
evidence=android-evidence
mkdir -p "$evidence"
exec > >(tee "$evidence/r95-smoke.txt") 2>&1

bash tests/android/isolate-emulator.sh
"$ANDROID_HOME/build-tools/34.0.0/apksigner" verify --print-certs r95-apk/app-debug.apk
adb logcat -c
trap 'adb logcat -d -b crash -v brief > "$evidence/r95-crashes.txt" || true' EXIT
adb install r95-apk/app-debug.apk
adb shell dumpsys package "$package" | sed -n '/versionCode=/p; /versionName=/p'
adb shell am start -W -n "$package/com.hmoobgod.bfrevivedsync.MainActivity"
python3 tests/android/r95_smoke.py "$evidence"
