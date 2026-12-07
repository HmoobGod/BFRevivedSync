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

## Verified R98 release candidate

Android 14 passed all 13 on-device tests for commit `e0324094b861c0d9de83d283e16c7cb7cc7d7b4e`, tree `437e4b027180481aaa7ffbcd6f74f6b48d049b60`, on `r98-foreground-release`. The app installed under the diagnostic package and the production package built unsigned from the same 343 source files. The artifact includes both diagnostic APKs, the production APK, exact source, Android logs, screenshots and performance measurements. [Android run 47915419215](https://github.com/HmoobGod/BFRevivedSync/actions/runs/47915419215) · [Job 146963826033](https://github.com/HmoobGod/BFRevivedSync/actions/runs/47915419215/job/146963826033) · [GitHub artifact 16104315650](https://github.com/HmoobGod/BFRevivedSync/actions/runs/47915419215/artifacts/16104315650) · [Drive archive](https://drive.google.com/file/d/17K9wq9PiQB2iGaF0iF_wIS4J_qjA9fjt/view)

| File | SHA-256 |
| --- | --- |
| Evidence archive | `da6c794d765ab76011f02a4ab5bca1d2047bab5a843024365dd038d9c9fc4a9a` |
| `app-release-unsigned.apk` | `0d4943973cf29d8ccc4e029e0639eb777d4203a5b83b03c0986083391bdcabb6` |
| `app-debug.apk` | `a9956cba6160ea79df34f2ed1828eac78271bbdcb5d67541d40c9f67b110efc8` |
| `app-debug-androidTest.apk` | `8833d6083baa2683eba21bbe7ea2a1bd687336650fdac42fed31f85da4354c84` |
| `exact-source.zip` | `c51a67ef92a9caa20b63d96a045c7c707c9d1b000c66403a8b980de9821a718f` |

Foreground Sync All captured 1,201 synthetic owned copies through WebView and verified every cell across all eight AI tables against a separate private export. Unchanged sync made zero POSTs. Equipment changes, acquisitions, removals with historical detail, lost allocation and write responses, stale revision, quota rejection and recovery, session expiration and a workbook missing the approval marker were exercised. The system document picker saved the exact export in Downloads. Java and Python matched all 177 RAW chunks across both plans, both pointer bodies and fingerprints, and the persistent file journal state and checksum.

| Synthetic Android scenario | Reads before → after | Writes before → after | Wall seconds before → after | App PSS MiB before → after |
| --- | ---: | ---: | ---: | ---: |
| Initial sync, 1,201 copies | 773 → 594 | 51 → 51 | 14.81 → 14.14 | 126.9 → 123.1 |
| Unchanged | 18 → 15 | 0 → 0 | 4.27 → 2.68 | 116.3 → 145.2 |
| Equipment change | 710 → 543 | 41 → 41 | 8.11 → 6.92 | 144.1 → 136.8 |

These are single observations from two synthetic Android 14 runs with the same fixture. Request totals include the existing ledger and roster path. Revision fencing was consolidated and the unchanged case reused a verified checkpoint bound to the exact pointer and revision. End-to-end write counts were unchanged between runs. App PSS rose on the unchanged sample. [Foreground baseline 47913356415](https://github.com/HmoobGod/BFRevivedSync/actions/runs/47913356415)

The WorkManager smoke test verified successful execution with background retry disabled and no authorization. The optional worker resumes a previously captured and verified snapshot only with silent authorization. Private acceptance is still required for normal Android My Summoner sign-in, Google OAuth, the prepared disposable workbook's real metadata and Drive revision behavior, and authenticated background resume. The canonical version 87 production APK awaits signing with the existing release identity after private acceptance. The synthetic emulator used no account credentials and touched neither the live tracker nor the game account.

Recovery points remain R95 candidate `a5569d598afc409bb53ab2adbae3ae9c5c6f60dd`, R96 tested `de202d0300f055d5d45b76051efa5c2342a94bbe`, and R97 incremental checkpoint `ab7bc8098a42f580e11a84a0ff5450659fc837e2` with tested source `eda09854214d5a88002bdca6888322f46aceec07`. [R96 evidence](https://drive.google.com/file/d/14myaN_n7N1wiGqlCbmZx0wBnQutNFk1w/view) · [R97 incremental evidence](https://drive.google.com/file/d/1hdDABcVoDsKRuKlvAg6765_gnrkpYs-T/view)
