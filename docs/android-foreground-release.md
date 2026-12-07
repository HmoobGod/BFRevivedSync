# Android foreground release acceptance

The production package is `com.hmoobgod.bfrevivedsync`. The Android emulator uses the debug-signed diagnostic package and the same application source. Build receipts include the unsigned production APK, both debug APKs, exact source and SHA-256 hashes. R95 remains the prior release candidate. R96 and R97 remain recovery points.

## Acceptance checks

| Check | Required evidence |
| --- | --- |
| Install and launch | Clean Android 14 installation, the instrumented Sync All flow and an exact unsigned production build from the tested source |
| Inventory and publication | At least 1,200 owned copies from the synthetic WebView profile, eight pointer-referenced tables with matching literal hashes, and the exact document-picker export |
| Delta | Zero POSTs on an unchanged capture, fewer staged writes for equipment changes, additions in current inventory and removals preserved in historical details |
| Safety and recovery | Stop on an invalid revision or workbook, preserve the old pointer until all replacement and retained tables verify, recover lost allocation and value responses without duplicate writes, and pause at quota rejection |
| Session | Expired capture blocks Sheets calls. OAuth can only use the approved file and exact `drive.file` scope |
| Production acceptance | A privately approved disposable workbook verifies real grant, metadata, revision and literal-readback semantics before signing or live use |
| Background | An opt-in retry may resume a durable foreground snapshot if silent Google authorization is already available. Capture and any interactive consent stay in the foreground |

## Workbook preparation

AI publication is opt-in in Settings. It requires the existing approved tracker grant, an explicit workbook-level developer metadata marker with key `bf_revived_ai_workbook` and value `foreground-v1`, and one 1×1 sheet titled `BF AI Pointer` with sheet-level developer metadata key `bf_revived_ai_grid_owner` and value `pointer`. The first pointer cell may be empty. Private Google acceptance needs a diagnostic build explicitly bound to a disposable tracker and its owner-approved OAuth client. The canonical build keeps its designated tracker binding. Automated development uses an in-process Sheets simulator and network-isolated Android guests.

The adapter checks the returned spreadsheet ID, role metadata, tab titles, grid dimensions, raw offsets and literal string values. It creates only new hidden tabs with fresh IDs and their role metadata in the same batch. Ledger and roster tabs cannot serve as AI publication grids. It never edits manual tabs through the staged publisher. A private journal and verified ledger checkpoint allow recovery, and the visible pointer changes only after exact readback. Ambiguous revisions stop the stage. The current allocation scheme keeps previous generations and refuses to exceed the workbook cell budget. No automatic clearing or deletion is enabled.
