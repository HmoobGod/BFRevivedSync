#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
echo 'e56e8d285061dccb0a5c788e6ffb4c2d65859ef5422321f8c87e148d25816b5f  vendor/bf-revived-sync-r01-addon.zip' | sha256sum -c -
unzip -q vendor/bf-revived-sync-r01-addon.zip -d "$tmp/vendor"
mkdir "$tmp/classes"
source offline/ai/host-json-stubs.sh
javac --release 8 -sourcepath "app/src/main/java:$tmp/vendor/bf-sync-r01/src:offline/ai:$tmp/stubs" -d "$tmp/classes" offline/ai/com/hmoobgod/bfrevivedsync/AiTablesTest.java
java -Xmx512m -cp "$tmp/classes" com.hmoobgod.bfrevivedsync.AiTablesTest
javac --release 8 -sourcepath "app/src/main/java:$tmp/vendor/bf-sync-r01/src:offline/ai:$tmp/stubs" -cp "$tmp/classes" -d "$tmp/classes" offline/ai/com/hmoobgod/bfrevivedsync/AiBuildViewTest.java
java -Xmx512m -cp "$tmp/classes" com.hmoobgod.bfrevivedsync.AiBuildViewTest
javac --release 8 -sourcepath "app/src/main/java:$tmp/vendor/bf-sync-r01/src:tests:$tmp/stubs" -cp "$tmp/classes" -d "$tmp/classes" tests/com/hmoobgod/bfrevivedsync/R99ObservedScanTest.java
java -Xmx512m -cp "$tmp/classes" com.hmoobgod.bfrevivedsync.R99ObservedScanTest
javac --release 8 -sourcepath "app/src/main/java:$tmp/vendor/bf-sync-r01/src:tests:$tmp/stubs" -cp "$tmp/classes" -d "$tmp/classes" tests/com/hmoobgod/bfrevivedsync/R207HistoryHashTest.java
java -Xmx192m -cp "$tmp/classes" com.hmoobgod.bfrevivedsync.R207HistoryHashTest
javac --release 8 -sourcepath "app/src/main/java:$tmp/vendor/bf-sync-r01/src:tests:$tmp/stubs" -cp "$tmp/classes" -d "$tmp/classes" tests/com/hmoobgod/bfrevivedsync/R103LedgerFixture.java
java -Xmx512m -cp "$tmp/classes" com.hmoobgod.bfrevivedsync.R103LedgerFixture
javac --release 8 -sourcepath "app/src/main/java:$tmp/vendor/bf-sync-r01/src:tests:$tmp/stubs" -cp "$tmp/classes" -d "$tmp/classes" tests/com/hmoobgod/bfrevivedsync/R105BackgroundRetryTest.java
java -Xmx512m -cp "$tmp/classes" com.hmoobgod.bfrevivedsync.R105BackgroundRetryTest
javac --release 8 -sourcepath "app/src/main/java:$tmp/vendor/bf-sync-r01/src:tests:$tmp/stubs" -cp "$tmp/classes" -d "$tmp/classes" tests/com/hmoobgod/bfrevivedsync/R108PendingRecoveryTest.java
java -Xmx512m -cp "$tmp/classes" com.hmoobgod.bfrevivedsync.R108PendingRecoveryTest
javac --release 8 -sourcepath "app/src/main/java:$tmp/vendor/bf-sync-r01/src:tests:$tmp/stubs" -cp "$tmp/classes" -d "$tmp/classes" tests/com/hmoobgod/bfrevivedsync/R110SourceProofTest.java
java -Xmx512m -cp "$tmp/classes" com.hmoobgod.bfrevivedsync.R110SourceProofTest
javac --release 8 -sourcepath "app/src/main/java:$tmp/vendor/bf-sync-r01/src:tests:$tmp/stubs" -cp "$tmp/classes" -d "$tmp/classes" tests/com/hmoobgod/bfrevivedsync/R112StableReadTest.java
java -Xmx512m -cp "$tmp/classes" com.hmoobgod.bfrevivedsync.R112StableReadTest
java -Xmx512m -cp "$tmp/classes" com.hmoobgod.bfrevivedsync.R88ProjectionTest
java -Xmx512m -cp "$tmp/classes" com.hmoobgod.bfrevivedsync.R91ProjectionReceiptTest
javac --release 8 -sourcepath "app/src/main/java:$tmp/vendor/bf-sync-r01/src:offline/ai:$tmp/stubs" -d "$tmp/classes" offline/ai/com/hmoobgod/bfrevivedsync/AiCompactDetailsTest.java
java -Xmx96m -cp "$tmp/classes" com.hmoobgod.bfrevivedsync.AiCompactDetailsTest
javac --release 8 -sourcepath "app/src/main/java:$tmp/vendor/bf-sync-r01/src:offline/ai:$tmp/stubs" -d "$tmp/classes" offline/ai/com/hmoobgod/bfrevivedsync/AiCompactBundleTest.java
java -Xmx64m -cp "$tmp/classes" com.hmoobgod.bfrevivedsync.AiCompactBundleTest

javac --release 8 -sourcepath "app/src/main/java:$tmp/vendor/bf-sync-r01/src:tests:$tmp/stubs" -cp "$tmp/classes" -d "$tmp/classes" tests/com/hmoobgod/bfrevivedsync/R148CapacityWindowTest.java
java -Xmx512m -cp "$tmp/classes" com.hmoobgod.bfrevivedsync.R148CapacityWindowTest

javac --release 8 -sourcepath "app/src/main/java:$tmp/vendor/bf-sync-r01/src:tests:$tmp/stubs" -cp "$tmp/classes" -d "$tmp/classes" tests/com/hmoobgod/bfrevivedsync/R151PackedLedgerFixture.java
java -Xmx512m -cp "$tmp/classes" com.hmoobgod.bfrevivedsync.R151PackedLedgerFixture

javac --release 8 -sourcepath "app/src/main/java:$tmp/vendor/bf-sync-r01/src:tests:$tmp/stubs" -cp "$tmp/classes" -d "$tmp/classes" tests/com/hmoobgod/bfrevivedsync/R160WorkbookBudgetTest.java
java -Xmx128m -cp "$tmp/classes" com.hmoobgod.bfrevivedsync.R160WorkbookBudgetTest

javac --release 8 -sourcepath "app/src/main/java:$tmp/vendor/bf-sync-r01/src:tests:$tmp/stubs" -cp "$tmp/classes" -d "$tmp/classes" tests/com/hmoobgod/bfrevivedsync/R161LedgerArchiveTest.java
java -Xmx64m -cp "$tmp/classes" com.hmoobgod.bfrevivedsync.R161LedgerArchiveTest "$tmp/r161-archives"
PYTHONPATH=offline/ai python3 - "$tmp/r161-archives" <<'PY161'
import json,sys,zipfile
from pathlib import Path
from ledger_archive import verify
from grid_recovery import file_digest
for path in Path(sys.argv[1]).glob('*.zip'):
    with zipfile.ZipFile(path) as z: source=json.loads(z.read('manifest.json'))['source']
    print('R161 Python independent ZIP verification:',path.name,verify(path,file_digest(path),source)['verified_rows'])
PY161

javac --release 8 -sourcepath "app/src/main/java:$tmp/vendor/bf-sync-r01/src:tests:$tmp/stubs" -cp "$tmp/classes" -d "$tmp/classes" tests/com/hmoobgod/bfrevivedsync/R162StableReceiptTest.java
java -Xmx512m -cp "$tmp/classes" com.hmoobgod.bfrevivedsync.R162StableReceiptTest

javac --release 8 -sourcepath "app/src/main/java:$tmp/vendor/bf-sync-r01/src:tests:$tmp/stubs" -cp "$tmp/classes" -d "$tmp/classes" tests/com/hmoobgod/bfrevivedsync/R163ArchiveExportTest.java
java -Xmx64m -cp "$tmp/classes" com.hmoobgod.bfrevivedsync.R163ArchiveExportTest

javac --release 8 -sourcepath "app/src/main/java:$tmp/vendor/bf-sync-r01/src:tests:$tmp/stubs" -cp "$tmp/classes" -d "$tmp/classes" tests/com/hmoobgod/bfrevivedsync/R164ArchiveLeaseTest.java
java -Xmx64m -cp "$tmp/classes" com.hmoobgod.bfrevivedsync.R164ArchiveLeaseTest

bash offline/ai/test-compact-publication.sh

javac --release 8 -sourcepath "app/src/main/java:$tmp/vendor/bf-sync-r01/src:offline/ai:$tmp/stubs" -cp "$tmp/classes" -d "$tmp/classes" offline/ai/com/hmoobgod/bfrevivedsync/AiPackedDetailsTest.java
java -Xmx96m -cp "$tmp/classes" com.hmoobgod.bfrevivedsync.AiPackedDetailsTest

javac --release 8 -sourcepath "app/src/main/java:$tmp/vendor/bf-sync-r01/src:tests:$tmp/stubs" -cp "$tmp/classes" -d "$tmp/classes" tests/com/hmoobgod/bfrevivedsync/R173CleanupEvidenceTest.java
java -Xmx64m -cp "$tmp/classes" com.hmoobgod.bfrevivedsync.R173CleanupEvidenceTest

javac --release 8 -sourcepath "app/src/main/java:$tmp/vendor/bf-sync-r01/src:tests:$tmp/stubs" -cp "$tmp/classes" -d "$tmp/classes" tests/com/hmoobgod/bfrevivedsync/R190ChangeIndexTest.java
java -Xmx192m -cp "$tmp/classes" com.hmoobgod.bfrevivedsync.R190ChangeIndexTest

javac --release 8 -sourcepath "app/src/main/java:$tmp/vendor/bf-sync-r01/src:tests:$tmp/stubs" -cp "$tmp/classes" -d "$tmp/classes" tests/com/hmoobgod/bfrevivedsync/R191ChangeJournalTest.java
java -Xmx192m -cp "$tmp/classes" com.hmoobgod.bfrevivedsync.R191ChangeJournalTest

javac --release 8 -sourcepath "app/src/main/java:$tmp/vendor/bf-sync-r01/src:tests:$tmp/stubs" -cp "$tmp/classes" -d "$tmp/classes" tests/com/hmoobgod/bfrevivedsync/R192ChangeReceiptTest.java
java -Xmx192m -cp "$tmp/classes" com.hmoobgod.bfrevivedsync.R192ChangeReceiptTest
javac --release 8 -sourcepath "app/src/main/java:$tmp/vendor/bf-sync-r01/src:tests:$tmp/stubs" -cp "$tmp/classes" -d "$tmp/classes" tests/com/hmoobgod/bfrevivedsync/R210VerifiedExportTest.java
java -Xmx192m -cp "$tmp/classes" com.hmoobgod.bfrevivedsync.R210VerifiedExportTest

javac --release 8 -sourcepath "app/src/main/java:tests:$tmp/stubs" -cp "$tmp/classes" -d "$tmp/classes" tests/com/hmoobgod/bfrevivedsync/R194ResponseMeterTest.java
java -Xmx64m -cp "$tmp/classes" com.hmoobgod.bfrevivedsync.R194ResponseMeterTest

# R198 shared exact read subdivision; Android wire fixture is a separate gate.
javac --release 8 -sourcepath "app/src/main/java:$tmp/vendor/bf-sync-r01/src:tests:$tmp/stubs" -cp "$tmp/classes" -d "$tmp/classes" tests/com/hmoobgod/bfrevivedsync/R198ReadFallbackTest.java
java -Xmx192m -cp "$tmp/classes" com.hmoobgod.bfrevivedsync.R198ReadFallbackTest

# R208 private wide ledger planning; native wire remains a separate gate.
javac --release 8 -sourcepath "app/src/main/java:$tmp/vendor/bf-sync-r01/src:tests:$tmp/stubs" -cp "$tmp/classes" -d "$tmp/classes" tests/com/hmoobgod/bfrevivedsync/R208WideLedgerTest.java
java -Xmx192m -cp "$tmp/classes" com.hmoobgod.bfrevivedsync.R208WideLedgerTest

# R209 response-local sharing: desktop identity/digest regression, native parser separately.
javac --release 8 -sourcepath "app/src/main/java:$tmp/vendor/bf-sync-r01/src:tests:$tmp/stubs" -cp "$tmp/classes" -d "$tmp/classes" tests/com/hmoobgod/bfrevivedsync/R209LiteralPoolTest.java
java -Xmx192m -cp "$tmp/classes" com.hmoobgod.bfrevivedsync.R209LiteralPoolTest

# R211 isolated capture-only export and delta refusal.
javac --release 8 -sourcepath "app/src/main/java:$tmp/vendor/bf-sync-r01/src:tests:$tmp/stubs" -cp "$tmp/classes" -d "$tmp/classes" tests/com/hmoobgod/bfrevivedsync/R211CaptureExportTest.java
java -Xmx192m -cp "$tmp/classes" com.hmoobgod.bfrevivedsync.R211CaptureExportTest "$tmp/r211-capture.json" "$tmp/r213-later.json"
PYTHONPATH=offline/ai python3 offline/ai/capture_reader.py "$tmp/r211-capture.json" --sha256 "$(sha256sum "$tmp/r211-capture.json" | cut -d' ' -f1)"

# Independently compare two actual Java exports; no remote or owner data.
PYTHONPATH=offline/ai python3 - "$tmp/r211-capture.json" "$tmp/r213-later.json" <<'PY213'
import hashlib,sys
from pathlib import Path
from capture_compare import compare_bytes
old,new=(Path(p).read_bytes() for p in sys.argv[1:])
r=compare_bytes(old,new,earlier_sha256=hashlib.sha256(old).hexdigest(),later_sha256=hashlib.sha256(new).hexdigest(),details=True)
assert r['earlier']['record_counts']['UNITS']==r['later']['record_counts']['UNITS']==5000
assert r['category_counts']['UNITS']['UNIT_ONLY_IN_EARLIER_CAPTURE']==r['category_counts']['UNITS']['UNIT_ONLY_IN_LATER_CAPTURE']==1
assert r['changed_observed_fields']['UNITS']=={'level':1}
assert len(r['events'])==5 and not r['deletions_confirmed'] and not r['acquisitions_confirmed']
assert {e['field'] for e in r['events']}=={None,'level','dual_bb','locked'}
assert r['earlier']['expected_file_sha256_matched'] and r['later']['expected_file_sha256_matched']
print('R213 independent Java/Python capture pair PASS: 5000 copies each; five provisional events; exact file and snapshot hashes; missing field not deletion.')
PY213

# R216 cached unchanged proof: source before expected table plan, same stable observation.
javac --release 8 -sourcepath "app/src/main/java:$tmp/vendor/bf-sync-r01/src:tests:$tmp/stubs" -cp "$tmp/classes" -d "$tmp/classes" tests/com/hmoobgod/bfrevivedsync/R216DeferredProofTest.java
java -Xmx192m -cp "$tmp/classes" com.hmoobgod.bfrevivedsync.R216DeferredProofTest

# R217 transactional wide streaming history proof (native parser separately).
javac --release 8 -sourcepath "app/src/main/java:$tmp/vendor/bf-sync-r01/src:tests:$tmp/stubs" -cp "$tmp/classes" -d "$tmp/classes" tests/com/hmoobgod/bfrevivedsync/R217HistoryScanTest.java
java -Xmx64m -cp "$tmp/classes" com.hmoobgod.bfrevivedsync.R217HistoryScanTest

# R218 read-only capacity diagnostic arithmetic; admission still counts all grids.
javac --release 8 -sourcepath "app/src/main/java:$tmp/vendor/bf-sync-r01/src:tests:$tmp/stubs" -cp "$tmp/classes" -d "$tmp/classes" tests/com/hmoobgod/bfrevivedsync/R218CapacityTest.java
java -Xmx64m -cp "$tmp/classes" com.hmoobgod.bfrevivedsync.R218CapacityTest

# R223 current-inventory scale: fixed pre-optimization table digests across membership changes.
javac --release 8 -sourcepath "app/src/main/java:$tmp/vendor/bf-sync-r01/src:tests:$tmp/stubs" -cp "$tmp/classes" -d "$tmp/classes" tests/com/hmoobgod/bfrevivedsync/R223CurrentLedgerFixture.java
java -Xmx192m -cp "$tmp/classes" com.hmoobgod.bfrevivedsync.R223CurrentLedgerFixture
