#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
PYTHONPATH=offline/ai python3 -m unittest discover -s offline/ai -p test_grouped_verify.py -v
PYTHONPATH=offline/ai python3 -m unittest discover -s offline/ai -p test_shadow_stage.py -v
PYTHONPATH=offline/ai python3 -m unittest discover -s offline/ai -p test_shadow_sync.py -v
PYTHONPATH=offline/ai python3 -m unittest discover -s offline/ai -p test_candidate_source.py -v
PYTHONPATH=offline/ai python3 -m unittest discover -s offline/ai -p test_remote_intent.py -v
PYTHONPATH=offline/ai python3 -m unittest discover -s offline/ai -p test_category_extension.py -v
javac --release 8 -sourcepath app/src/main/java -d "$tmp" tests/com/hmoobgod/bfrevivedsync/JsonDriveReadTransportTest.java tests/com/hmoobgod/bfrevivedsync/JsonHistoricalReadSessionTest.java tests/com/hmoobgod/bfrevivedsync/JsonDriveCooldownTest.java tests/com/hmoobgod/bfrevivedsync/JsonHistoricalQueryTest.java tests/com/hmoobgod/bfrevivedsync/JsonDiagnosticPlanTest.java
java -Xmx32m -cp "$tmp" com.hmoobgod.bfrevivedsync.JsonDriveReadTransportTest
java -Xmx32m -cp "$tmp" com.hmoobgod.bfrevivedsync.JsonHistoricalReadSessionTest
java -Xmx32m -cp "$tmp" com.hmoobgod.bfrevivedsync.JsonDriveCooldownTest
java -Xmx32m -cp "$tmp" com.hmoobgod.bfrevivedsync.JsonHistoricalQueryTest

java -Xmx32m -cp "$tmp" com.hmoobgod.bfrevivedsync.JsonDiagnosticPlanTest

# Diagnostic-only CAS protocol: host synthetic HTTPS, no real credentials.
javac --release 8 -sourcepath app/src/main/java -cp "$tmp" -d "$tmp" app/src/jsonDiagnostic/java/com/hmoobgod/bfrevivedsync/JsonDisposableCas.java tests/com/hmoobgod/bfrevivedsync/JsonDisposableCasTest.java
java -Xmx32m -cp "$tmp" com.hmoobgod.bfrevivedsync.JsonDisposableCasTest

javac --release 8 -sourcepath app/src/main/java -cp "$tmp" -d "$tmp" app/src/jsonDiagnostic/java/com/hmoobgod/bfrevivedsync/JsonCasAttempt.java tests/com/hmoobgod/bfrevivedsync/JsonCasAttemptTest.java
java -Xmx32m -cp "$tmp" com.hmoobgod.bfrevivedsync.JsonCasAttemptTest
