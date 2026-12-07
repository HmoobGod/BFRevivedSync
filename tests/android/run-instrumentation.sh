#!/usr/bin/env bash
set -euo pipefail

package=com.hmoobgod.bfrevivedsync.diagnostic
test_class=com.hmoobgod.bfrevivedsync.AndroidRuntimeTest
evidence=android-evidence
mkdir -p "$evidence"

collect_evidence() {
    adb logcat -d -b crash -v brief > "$evidence/android-crashes.txt" || true
    adb pull "/sdcard/Android/data/$package/files/android-test/." "$evidence" >/dev/null 2>&1 || true
}
trap collect_evidence EXIT
bash tests/android/isolate-emulator.sh | tee "$evidence/emulator.txt"
adb logcat -c
adb install app/build/outputs/apk/debug/app-debug.apk
adb install -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk

test_methods=(
    bulkReviewUsesRealWebViewAndRejectsIncompleteProfile
    expiredGameSessionStopsCapture
    rateLimitedGameSessionSuppressesRetry
    unsignedInPageRefusesSync
    sheetsPublicationUsesIndexedReadbackAndStopsOnErrors
    offlineNavigationKeepsFailureStatus
    seedPersistentSession
    retainsAndClearsSessionAfterProcessRestart
)

failed=0
for method in "${test_methods[@]}"; do
    adb shell am force-stop "$package"
    # Each method runs in a fresh app process. The last two share only persisted app data.
    if adb shell am instrument -w -e class "$test_class#$method" \
        "$package.test/androidx.test.runner.AndroidJUnitRunner" | tee "$evidence/$method.txt" &&
        grep -Eq '^OK \(1 test\)[[:space:]]*$' "$evidence/$method.txt"; then
        echo "PASS $method"
    else
        echo "FAIL $method"
        failed=1
    fi
done
exit "$failed"
