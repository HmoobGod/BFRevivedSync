#!/usr/bin/env bash
set -euo pipefail

package=com.hmoobgod.bfrevivedsync.diagnostic
test_class=com.hmoobgod.bfrevivedsync.AndroidRuntimeTest
evidence=android-evidence
mkdir -p "$evidence"

collect_evidence() {
    adb logcat -d -s -v brief BF-Sync-Benchmark:I > "$evidence/sync-benchmarks.txt" || true
    adb logcat -d -b crash -v brief > "$evidence/android-crashes.txt" || true
    adb pull "/sdcard/Android/data/$package/files/android-test/." "$evidence" >/dev/null 2>&1 || true
}
trap collect_evidence EXIT
bash tests/android/isolate-emulator.sh | tee "$evidence/emulator.txt"
adb logcat -c
adb shell svc power stayon true
adb shell locksettings set-disabled true
# The Google launcher can show its own ANR over this disposable emulator's app.
# Tests start the diagnostic activity explicitly and do not use the launcher.
launcher=com.google.android.apps.nexuslauncher
if adb shell pm path "$launcher" | grep -q '^package:'; then
    adb shell am force-stop "$launcher"
    adb shell pm disable-user --user 0 "$launcher"
fi
adb install app/build/outputs/apk/debug/app-debug.apk
adb install -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk

test_methods=(
    bulkReviewUsesRealWebViewAndRejectsIncompleteProfile
    expiredGameSessionStopsCapture
    rateLimitedGameSessionSuppressesRetry
    unsignedInPageRefusesSync
    sheetsPublicationUsesIndexedReadbackAndStopsOnErrors
    syncAllExercisesSheetsWireAndRecovers
    offlineNavigationKeepsFailureStatus
    seedPersistentSession
    retainsAndClearsSessionAfterProcessRestart
)

failed=0
for method in "${test_methods[@]}"; do
    adb shell am force-stop "$package"
    adb shell input keyevent KEYCODE_WAKEUP
    adb shell wm dismiss-keyguard
    # Each method runs in a fresh app process. The last two share only persisted app data.
    limit=90
    if [[ "$method" == syncAllExercisesSheetsWireAndRecovers ]]; then limit=200; fi
    if timeout "${limit}s" adb shell am instrument -w -e class "$test_class#$method" \
        "$package.test/androidx.test.runner.AndroidJUnitRunner" | tee "$evidence/$method.txt" &&
        grep -Eq '^OK \(1 test\)[[:space:]]*$' "$evidence/$method.txt"; then
        echo "PASS $method"
    else
        echo "FAIL $method"
        adb exec-out screencap -p > "$evidence/$method-failure.png" || true
        adb shell dumpsys window | sed -n '/mCurrentFocus=/p; /mFocusedApp=/p; /mShowingLockscreen=/p'             > "$evidence/$method-window.txt" || true
        adb shell dumpsys activity lastanr > "$evidence/$method-last-anr.txt" || true
        failed=1
    fi
done
exit "$failed"
