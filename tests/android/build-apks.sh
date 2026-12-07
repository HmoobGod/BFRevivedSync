#!/usr/bin/env bash
set -euo pipefail

mkdir -p android-evidence
for attempt in 1 2 3; do
    log="android-evidence/gradle-build-$attempt.txt"
    if gradle --no-daemon :app:assembleDebug :app:assembleDebugAndroidTest :app:assembleRelease 2>&1 | tee "$log"; then
        exit 0
    else
        status=$?
    fi

    # Retry transport failures only. Preserve the exact result of compiler and test failures.
    if [[ $attempt == 3 ]] || ! grep -Eq 'Received status code (429|502|503|504)|Read timed out|Connect timed out|Connection reset' "$log"; then
        exit "$status"
    fi
    delay=$((attempt * 20))
    echo "Transient Gradle download failure. Retrying in $delay seconds."
    sleep "$delay"
done
