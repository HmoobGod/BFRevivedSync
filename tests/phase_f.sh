#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
unzip -q vendor/bf-revived-sync-r01-addon.zip -d "$tmp"
pkg=com.hmoobgod.bfrevivedsync
javac -source 8 -target 8 -sourcepath "app/src/main/java:app/src/phaseF/java:tests:$tmp/bf-sync-r01/src" -d "$tmp" app/src/phaseF/java/com/hmoobgod/bfrevivedsync/DrivePublication.java tests/DriveSnapshotTest.java tests/com/hmoobgod/bfrevivedsync/R21{0Verified,1Capture}ExportTest.java tests/AutoPolicyTest.java tests/SquadReviewTest.java tests/ReleaseInfoTest.java
for test in SquadReviewTest ReleaseInfoTest AutoPolicyTest R210VerifiedExportTest R211CaptureExportTest DriveSnapshotTest; do
  java -cp "$tmp" "$pkg.$test"
done
node tests/r73_bulk_capture_test.cjs
