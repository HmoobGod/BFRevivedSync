#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
mkdir -p "$tmp/stubs/android/util" "$tmp/classes"
echo 'e56e8d285061dccb0a5c788e6ffb4c2d65859ef5422321f8c87e148d25816b5f  vendor/bf-revived-sync-r01-addon.zip' | sha256sum -c -
unzip -q vendor/bf-revived-sync-r01-addon.zip -d "$tmp/vendor"
# Compile-only stand-ins for the existing legacy pointer parser dependency. They throw
# on invocation; this desktop suite does not validate Android parsing or AtomicFile.
cat > "$tmp/stubs/android/util/JsonToken.java" <<'STUB'
package android.util; public enum JsonToken { END_DOCUMENT, STRING, NUMBER }
STUB
cat > "$tmp/stubs/android/util/JsonReader.java" <<'STUB'
package android.util; import java.io.*; public final class JsonReader implements Closeable { public JsonReader(Reader r){throw new UnsupportedOperationException("compile-only stub");} public void beginObject(){throw new UnsupportedOperationException();} public void endObject(){throw new UnsupportedOperationException();} public void beginArray(){throw new UnsupportedOperationException();} public void endArray(){throw new UnsupportedOperationException();} public boolean hasNext(){throw new UnsupportedOperationException();} public String nextName(){throw new UnsupportedOperationException();} public String nextString(){throw new UnsupportedOperationException();} public void skipValue(){throw new UnsupportedOperationException();} public JsonToken peek(){throw new UnsupportedOperationException();} public void close(){throw new UnsupportedOperationException();} }
STUB
javac --release 8 -sourcepath "app/src/main/java:$tmp/vendor/bf-sync-r01/src:offline/ai:$tmp/stubs" -d "$tmp/classes" offline/ai/com/hmoobgod/bfrevivedsync/AiCompactPublicationTest.java offline/ai/com/hmoobgod/bfrevivedsync/AiPackedPublicationTest.java offline/ai/com/hmoobgod/bfrevivedsync/AiPackedBatchTest.java offline/ai/com/hmoobgod/bfrevivedsync/AiSegmentedPublicationTest.java
java -Xmx64m -cp "$tmp/classes" com.hmoobgod.bfrevivedsync.AiCompactPublicationTest "$@"

java -Xmx512m -cp "$tmp/classes" com.hmoobgod.bfrevivedsync.AiPackedPublicationTest
if [[ "${R150_SCALE:-0}" == 1 ]]; then java -Xmx512m -cp "$tmp/classes" com.hmoobgod.bfrevivedsync.AiPackedPublicationTest scale; fi

java -Xmx512m -cp "$tmp/classes" com.hmoobgod.bfrevivedsync.AiPackedBatchTest
if [[ "${R150_SCALE:-0}" == 1 ]]; then java -Xmx512m -cp "$tmp/classes" com.hmoobgod.bfrevivedsync.AiPackedBatchTest scale; fi

# Separate JVMs share only the persisted client journal/plan and mock-server state.
mkdir "$tmp/packed-restart"
java -Xmx96m -cp "$tmp/classes" com.hmoobgod.bfrevivedsync.AiPackedBatchTest seed-restart "$tmp/packed-restart"
java -Xmx96m -cp "$tmp/classes" com.hmoobgod.bfrevivedsync.AiPackedBatchTest recover-restart "$tmp/packed-restart"

R156_PARITY="$tmp/segmented-parity.json" java -Xmx512m -cp "$tmp/classes" com.hmoobgod.bfrevivedsync.AiSegmentedPublicationTest
python3 offline/ai/verify_segmented_java.py "$tmp/segmented-parity.json"
if [[ "${R150_SCALE:-0}" == 1 ]]; then java -Xmx512m -cp "$tmp/classes" com.hmoobgod.bfrevivedsync.AiSegmentedPublicationTest scale; fi

mkdir "$tmp/segmented-restart"
java -Xmx96m -cp "$tmp/classes" com.hmoobgod.bfrevivedsync.AiSegmentedPublicationTest seed-restart "$tmp/segmented-restart"
java -Xmx96m -cp "$tmp/classes" com.hmoobgod.bfrevivedsync.AiSegmentedPublicationTest recover-restart "$tmp/segmented-restart"

javac --release 8 -sourcepath "app/src/main/java:$tmp/vendor/bf-sync-r01/src:tests:$tmp/stubs" -cp "$tmp/classes" -d "$tmp/classes" tests/com/hmoobgod/bfrevivedsync/R193LedgerAnchorTest.java
java -Xmx192m -cp "$tmp/classes" com.hmoobgod.bfrevivedsync.R193LedgerAnchorTest "$tmp/r193-anchor.json"
PYTHONPATH=offline/ai python3 offline/ai/verify_change_anchor.py "$tmp/r193-anchor.json"

# R195 capacity refusal and migration at fictional current workbook dimensions.
javac --release 8 -sourcepath "app/src/main/java:$tmp/vendor/bf-sync-r01/src:offline/ai:$tmp/stubs" -cp "$tmp/classes" -d "$tmp/classes" offline/ai/com/hmoobgod/bfrevivedsync/R195CapacityMigrationTest.java
java -Xmx192m -cp "$tmp/classes" com.hmoobgod.bfrevivedsync.R195CapacityMigrationTest

# R196 segmented source format compatibility and cross-language suffix parity.
javac --release 8 -sourcepath "app/src/main/java:$tmp/vendor/bf-sync-r01/src:offline/ai:tests:$tmp/stubs" -cp "$tmp/classes" -d "$tmp/classes" offline/ai/com/hmoobgod/bfrevivedsync/R196SegmentedAnchorTest.java
java -Xmx192m -cp "$tmp/classes" com.hmoobgod.bfrevivedsync.R196SegmentedAnchorTest "$tmp/r196-anchor.json"
PYTHONPATH=offline/ai python3 offline/ai/verify_change_anchor.py "$tmp/r196-anchor.json"

# R197 matched retained-range grouping, capacity and fail-closed parity.
javac --release 8 -sourcepath "app/src/main/java:$tmp/vendor/bf-sync-r01/src:offline/ai:$tmp/stubs" -cp "$tmp/classes" -d "$tmp/classes" offline/ai/com/hmoobgod/bfrevivedsync/R197GroupedRetainedTest.java
java -Xmx192m -cp "$tmp/classes" com.hmoobgod.bfrevivedsync.R197GroupedRetainedTest
