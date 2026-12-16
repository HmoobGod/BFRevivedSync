#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
PYTHONPATH=offline/ai python3 -m unittest discover -s offline/ai -p test_grouped_verify.py -v
PYTHONPATH=offline/ai python3 -m unittest discover -s offline/ai -p test_shadow_stage.py -v
javac --release 8 -sourcepath app/src/main/java -d "$tmp" tests/com/hmoobgod/bfrevivedsync/JsonDriveReadTransportTest.java tests/com/hmoobgod/bfrevivedsync/JsonHistoricalReadSessionTest.java tests/com/hmoobgod/bfrevivedsync/JsonDriveCooldownTest.java tests/com/hmoobgod/bfrevivedsync/JsonHistoricalQueryTest.java tests/com/hmoobgod/bfrevivedsync/JsonDiagnosticPlanTest.java
java -Xmx32m -cp "$tmp" com.hmoobgod.bfrevivedsync.JsonDriveReadTransportTest
java -Xmx32m -cp "$tmp" com.hmoobgod.bfrevivedsync.JsonHistoricalReadSessionTest
java -Xmx32m -cp "$tmp" com.hmoobgod.bfrevivedsync.JsonDriveCooldownTest
java -Xmx32m -cp "$tmp" com.hmoobgod.bfrevivedsync.JsonHistoricalQueryTest

java -Xmx32m -cp "$tmp" com.hmoobgod.bfrevivedsync.JsonDiagnosticPlanTest
