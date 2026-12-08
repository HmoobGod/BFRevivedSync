# R98 private Android acceptance

The release candidate remains version 87. Use the separate `com.hmoobgod.bfrevivedsync.acceptance` package on a private Android device or persistent Google Play Android Virtual Device. It binds one approved disposable workbook at build time and rejects the designated production tracker and every other workbook before Google authorization or Sheets transport. The regular diagnostic and production packages retain their existing binding and signing paths.

## Prepare the private host

1. Use Android Studio or a private Android device with Play services and normal network access. On a persistent virtual device, retain its data and reuse the same locally held debug certificate between installs. Use a separate Android user profile or virtual device when available. Do not copy its app data, Google session or My Summoner session into development evidence.
2. Get the owner's approval for the exact disposable workbook and Android OAuth project. Use the existing local debug signing identity reported by `gradle :app:signingReport`. Register an Android OAuth client for `com.hmoobgod.bfrevivedsync.acceptance` and that certificate's SHA-1. Enable Drive, Sheets and Picker and include the private Google test user if the project is in testing. Keep the diagnostic key on the host. The production signing key and OAuth client are independent.
3. Build using Gradle 8.7, Java 17 and Android SDK 34. Set `BF_ACCEPTANCE_WORKBOOK` locally to the exact disposable workbook ID, then run `gradle --no-daemon :app:assemblePrivateAcceptance` and install `app/build/outputs/apk/privateAcceptance/app-privateAcceptance.apk`. Keep that APK private because it embeds the disposable workbook ID. The CI workflow uses the fictional `-PbfAcceptanceFixture=true` binding and rejects a real local binding variable.

## Prepare the approved disposable workbook

Start with a fresh workbook approved for acceptance. Use Sheets `spreadsheets.batchUpdate` in the owner's authorized session. The following request adds the ledger, a 1×1 pointer and the two ownership markers. The existing default tab can serve as the manual-data sentinel. The roster and staged tabs are created by the app. Confirm the request URL's workbook ID against the approved ID before submission.

```json
{
  "requests": [
    {"addSheet":{"properties":{"sheetId":19000,"title":"BF Sync Observations v1","gridProperties":{"rowCount":1000,"columnCount":12}}}},
    {"addSheet":{"properties":{"sheetId":19001,"title":"BF AI Pointer","gridProperties":{"rowCount":1,"columnCount":1}}}},
    {"createDeveloperMetadata":{"developerMetadata":{"metadataKey":"bf_revived_ai_workbook","metadataValue":"foreground-v1","visibility":"DOCUMENT","location":{"spreadsheet":true}}}},
    {"createDeveloperMetadata":{"developerMetadata":{"metadataKey":"bf_revived_ai_grid_owner","metadataValue":"pointer","visibility":"DOCUMENT","location":{"sheetId":19001}}}}
  ]
}
```

Write this literal header to `'BF Sync Observations v1'!A1:L1` with `valueInputOption=RAW`. Leave the pointer empty.

```text
snapshot_id,account_scope,category,snapshot_at,coverage,record_id,last_seen_at,field,value,field_observed_at,source,status
```

On the default manual tab, set a synthetic text cell, a formula and a note. Verify their original literal/formula/note values again after every acceptance scenario.

## Execute and record acceptance

| Scenario | Pass condition |
| --- | --- |
| Sign in and grant | Normal interactive My Summoner sign-in works. Check Sheets accepts the exact approved Google Picker file with the per-file scope. The application verifies the workbook marker, literal header and managed pointer before a write. |
| First foreground Sync All | Real Sheets accepts scoped requests and the captured account remains read-only. The eight pointer references resolve to owned grids. Literal readback matches each table digest. Real Drive revision transitions permit the stage to complete. |
| Unchanged sync | The pointer stays identical and the app reports no changed fields and no Sheets writes. |
| Incremental sync | A naturally observed account change publishes only changed tables, leaves matching tables referenced, and preserves historical rows. Keep the game account untouched while testing. |
| Interrupted sync | Interrupt the app after staging has started and check that the prior pointer still resolves. Resume Sync All and confirm exact readback before the new pointer appears. Record the sanitized stopping point if the real revision jumps ambiguously. |
| Optional background retry | Opt in and verify an existing pending upload resumes only when silent authorization is available. Complete any interactive consent in the foreground. |
| Preservation | Manual text, formula and note remain identical. The independent Android synthetic regression suite still passes. |

Keep private acceptance evidence to pass/fail outcomes, allowed operation names, counts and elapsed time. Keep workbook IDs, tab contents, account details, auth responses, cookies, tokens, screen captures and device/AVD data on the private host. Version 87 remains unsigned until the real foreground acceptance checks pass. Platform references include the [Android Google Picker](https://developers.google.com/workspace/drive/picker/guides/desktop-mobile-picker), [Android certificate registration](https://developers.google.com/android/guides/client-auth) and [Drive version semantics](https://developers.google.com/workspace/drive/api/reference/rest/v3/files).

## Synthetic private-package verification

Android 14 run `47946472918`, job `147073156664`, passed all 13 existing tests plus the new private-acceptance test at commit `ddc079e4823402da6f95a4d6d36f1f61841a6ad7`, tree `b1765051cbbb25372109b076e6c7b8b1c981c7aa`. The private package used a fictional workbook and in-process transport. It refused the designated production workbook, an unrelated workbook and a mismatched Picker result. It wrote zero requests when the disposable fixture lacked approval, verified all eight tables for the prepared 72-copy fixture and wrote zero requests on unchanged sync. Existing large-inventory, incremental, pointer-last, recovery, session and Downloads checks passed again. The recovered export still matched all 177 RAW chunks, both pointer bodies, both fingerprints and the file journal byte for byte with Python. [Android run](https://github.com/HmoobGod/BFRevivedSync/actions/runs/47946472918) · [GitHub artifact 16117046484](https://github.com/HmoobGod/BFRevivedSync/actions/runs/47946472918/artifacts/16117046484) · [Drive evidence](https://drive.google.com/file/d/1_vDdGfyY0_xGRrXAHtZmkQCLbX94eAck/view)

| Evidence file | SHA-256 |
| --- | --- |
| Evidence ZIP | `f37f90fc50e675132de99787532f36a9cf8094c56080ba443d723be6286d0794` |
| `exact-source.zip` | `65173b9e06f2c9b3a737b3d1f5c578d7840ddec9dbfe83986b84c17cf65c6f46` |
| `app-debug.apk` | `b2fab49a1c98492a6312d4fa962f7ba1dff137fd47b6e23a3fb0791db12a7cdf` |
| `app-debug-androidTest.apk` | `17ad86c9b18f1554b7a644080e3bb3f221ad210debbb616240183c0fb0c9d514` |
| `app-release-unsigned.apk` | `4c387baaf2253abc6f934555edd3bb17c17069b7108978b7fdc057575d35f431` |

Private production acceptance is pending. The Work host had no Android runtime, ADB, KVM device or attached interactive private Android device. The prerequisites are a private Play-enabled device or persistent Google Play AVD with a stable local debug certificate, an explicitly approved disposable workbook, and an Android OAuth registration for the acceptance package and that certificate. My Summoner sign-in, Google consent, real Drive revision behavior and silent background resume still require that session. The live tracker and game account were untouched. The verified R98 release candidate and the R95, R96 and R97 recovery points remain preserved.

## Owner phone acceptance

Install the private version 87 acceptance APK alongside the existing production app. The delivered APK is built from the same app source as the verified Android run and is bound to the owner-approved disposable workbook. The workbook's literal 12-column ledger header, workbook marker, one-cell pointer, and synthetic manual text, formula and note passed readback before delivery.

1. In the existing BF Sync Google Cloud project, add an Android OAuth client for `com.hmoobgod.bfrevivedsync.acceptance` and the acceptance APK's public SHA-1. Use the existing project, API enablement and eligible test user. Keep the production client in place.
2. On the phone, open **BF Sync Private Acceptance** and sign in through **My Summoner**. Open **Settings → Check Sheets → Authorize** and select **BF Sync Acceptance** in the Google Picker. Confirm the app says the tracker sync header was verified.
3. Choose **Settings → AI spreadsheet publication → Enable on Sync All**. Run **Sync All**, approve **Upload bulk** if prompted, and wait for **All eight AI tables verified.**
4. Run **Sync All** once more. Record whether the app reports unchanged or a verified natural delta. Report the exact status or error text with account details omitted. The preexisting manual text, formula, and note can be verified afterwards using only their synthetic range.

Fault injection, synthetic interruption recovery and the default-off background path are already covered by automated Android tests. The first successful real sync and one repeat are the remaining owner steps for foreground acceptance. Leave optional background retries off for this pass. Prepare the production candidate using the existing signing identity only after the real foreground gates and manual range check pass.

Local acceptance build verification passed package, version, signature, exact workbook binding and ZIP alignment checks. The 17 acceptance-variant JVM tests, 48 offline Java assertions and 10 Python tests passed. The 14 prior Android transcripts were recovered from the exact matching artifact, and Python and Java still matched all 177 RAW chunks. The workbook-bound APK stayed private. SHA-256 `5a755a3a084c2f16018802cc55e2c68ce41582f8cde06cc8866345d0496c0b67`. Real authentication and live foreground sync are pending.

## Disposable workbook readback before phone acceptance

The signed private version 87 APK matched SHA-256 `5a755a3a084c2f16018802cc55e2c68ce41582f8cde06cc8866345d0496c0b67` in Drive and on disk, and its dedicated acceptance certificate verified. The 14 Android emulator transcripts matched tested source `ddc079e4823402da6f95a4d6d36f1f61841a6ad7`. The original unsigned R98 production artifact also matched its recorded hash. [Android run](https://github.com/HmoobGod/BFRevivedSync/actions/runs/47946472918)

A read-only check of the approved disposable workbook found three setup tabs, the expected ledger header, a blank first ledger data cell and a blank managed pointer. There were zero hidden publication grids. The synthetic manual text, formula, computed value and note all matched setup. The workbook is awaiting its first observed foreground publication. Phone sign-in, Google Picker consent and completion of both sync runs still require the phone statuses. Production signing remains gated on those results and a post-sync workbook check.

## Work emulator probe and private handoff

The R98 signed acceptance APK matched SHA-256 `5a755a3a084c2f16018802cc55e2c68ce41582f8cde06cc8866345d0496c0b67`. All 14 emulator transcripts from run `47946472918` matched tested source `ddc079e4823402da6f95a4d6d36f1f61841a6ad7`.

The Work Linux host exposed neither a KVM device nor CPU virtualization flags. Google's Emulator 37.3.10 and Android 14 Google Play x86_64 image revision 14 passed the Google SDK download checksums. The emulator launched a clean local AVD with software CPU emulation and a loopback ADB server. Android boot did not complete within 320 seconds and ADB never reported a device. The Work session also lacks an Android display that the owner can take over. No user accounts or authorized sessions were used in the probe. [Android Emulator command-line reference](https://developer.android.com/studio/run/emulator-commandline)

The approved disposable workbook still had only its three setup tabs. The pointer and first ledger data cell remained blank, and the synthetic manual text, formula, and note matched setup. Live extraction, publication, incremental sync, exact readback, fault recovery and authenticated background retry remain pending. The production tracker, game account and signing identity were preserved.

## Private Windows emulator handoff

The available Work session exposes browser interaction and a restricted Linux command environment. It has no interactive Android takeover surface. Keep owner sign-in on a device under the owner's control. The existing acceptance APK and dedicated OAuth identity can be reused unchanged.

1. On the owner's Windows PC, open a local Codex PowerShell session and use Android Studio Device Manager to start a dedicated Pixel AVD with the Android 14 x86_64 Google Play image. Enable hardware acceleration if Android Studio reports it unavailable. Retain the AVD's local data between sessions.
2. In local Codex, verify the signed version 87 APK against the recorded SHA-256, then select only that AVD by its explicit ADB serial. Install `com.hmoobgod.bfrevivedsync.acceptance` there. Keep ADB and the emulator console local.
3. The owner can enter Google and My Summoner credentials directly in the emulator window. Use the existing BF Sync Cloud project and the separate Android OAuth client defined above. Grant the app access only to **BF Sync Acceptance** in Google Picker.
4. After the owner consents, keep the same local AVD for the first Sync All, repeat, foreground recovery and optional background retry. Collect only status and aggregate verification results. Keep the installed production app, production tracker and game state outside these operations.

Android Studio can stop the virtual device between test sessions while retaining its data on that PC. GitHub Actions remains eligible for synthetic regression only. Firebase Android Device Streaming offers a no-cost allowance and resets the device after use, so it cannot retain the authorized session. Google's free E2 Compute Engine VM does not provide nested virtualization for an accelerated Android emulator. [Android virtual devices](https://developer.android.com/studio/run/managing-avds) · [Windows acceleration](https://developer.android.com/studio/run/emulator-acceleration) · [Local Codex on Windows](https://learn.chatgpt.com/docs/windows/windows-app) · [Device Streaming](https://developer.android.com/studio/run/android-device-streaming) · [Nested virtualization](https://docs.cloud.google.com/compute/docs/instances/nested-virtualization/overview)

## Continue Building in local Codex

```text
Continue BF Revived Sync R98 private Android acceptance using a local Windows Codex PowerShell session. Recover HmoobGod/BFRevivedSync branch r98-private-acceptance and tested code ddc079e4823402da6f95a4d6d36f1f61841a6ad7, Android run 47946472918 with 14 of 14 tests passed, and read docs/android-private-acceptance.md. Use the owner-only Drive master 1Fh9HylOp2qOtYQ_RQxkNdSRhtClb7I-d to locate the signed version 87 private acceptance APK and approved disposable workbook. Verify APK SHA-256 5a755a3a084c2f16018802cc55e2c68ce41582f8cde06cc8866345d0496c0b67.

Use Android Studio and the local Windows Android SDK to start or provision one dedicated hardware-accelerated Android 14 Google Play x86_64 AVD. Retain its local data. Select that AVD by its explicit ADB serial before installing the acceptance APK. Pause after the app launches so I can enter my own My Summoner and Google credentials and approve the exact disposable workbook in Google Picker. Reuse the existing acceptance application ID and OAuth certificate. Keep Android sessions, emulator data, credentials and any screen content on my PC. Use no remote ADB or CI for live acceptance.

Once I finish consent, independently verify live capture, Sync All, all eight AI tables, exact readback, unchanged or natural incremental changes, interrupted publication recovery and optional background retry on the same AVD. Background retry is limited to a saved verified upload. Use only the approved disposable workbook and verify the synthetic manual cells are preserved. Leave the live tracker, production installation, game account and existing signing identity intact. Keep evidence aggregate and sanitized. Save verified results to GitHub and the same Drive master. Prepare the production candidate only after private acceptance passes. Avoid paid services and speculative builds.
```

## R98 live acceptance repair

On the OnePlus 15, normal My Summoner sign-in and Google OAuth passed. The first Sync All verified 4,079 owned copies, 83,902 fields, 4,079 Omni boost values, 88,347 ledger rows across 75 confirmed chunks, and the complete membership manifest. Drive reported 10 then 12, and the old revision arithmetic blocked roster publication. The second attempt wrote no duplicate ledger rows and verified 4,079 current roster rows at a stable reported revision of 14 despite the successful roster write. The third attempt wrote no ledger rows, verified the unchanged roster and allocated eight hidden grids while Drive continued to report 15. The pointer stayed blank.

A bounded read-only recheck confirmed the eight hidden grid IDs 20000–20007, the existing roster tab, a blank pointer, eight blank sampled grid-start cells, and unchanged synthetic manual text, formula and note. The repair made no write to the disposable workbook.

Observed Drive versions now fence exact Sheets reads. Full literal ledger and roster evidence is required to retain the snapshot used by live AI publication. Recovery uses the existing durable intent and verifies the exact owned and hidden grid layout before reuse. Each pending RAW write is independently read back, with verified rows, current source and pointer checked before publishing the pointer last. An unresolved write is never blindly posted again. The old intent serialization and plan fingerprint were preserved so the app can resume its existing local intent after installation over version 87. Google Sheets revisions do not provide an atomic cross-client compare-and-set for this protocol, so the existing exclusive-writer requirement still applies.

The repair adds an Android 14 fixture for coalesced appends, a roster write with no reported revision change, allocation at the same revision, recovery of the same eight grids, a committed RAW write with a lost response, delayed revision advance, an unchanged run and a same-version source edit that must keep the old pointer. Owner testing remains paused.

Android 14 run `47989129296`, job `147216788554`, passed all 15 instrumentation tests at commit `2ebed0382e2590cc6b8e1dfdf407fc44d2711522` and tree `030e251e81cbdea580e6fb7737e41171c225b483`. The regression reused grids 20000–20007, preserved append counts, and withheld the pointer after a same-version source edit. The unchanged case made zero writes. The 17 acceptance-variant JVM tests, 23 ledger reconciliation assertions, 48 offline Java assertions, and 10 Python tests passed. The Android Downloads export and all 177 RAW chunks retained Java and Python parity. [Android run](https://github.com/HmoobGod/BFRevivedSync/actions/runs/47989129296) · [GitHub artifact 16136373614](https://github.com/HmoobGod/BFRevivedSync/actions/runs/47989129296/artifacts/16136373614) · [Synthetic evidence](https://drive.google.com/file/d/1Y7MHbDs8TnXjsE-xwYhmO7aUOAMkZiPY/view)

The synthetic evidence ZIP SHA-256 is `b2e905b8b8ab9b2072ec44fb4ff8c34f99d256d6665848c1883eceebc79ec78f`. The locally built version 88 acceptance APK verified as `com.hmoobgod.bfrevivedsync.acceptance`, signed with the existing version 87 acceptance certificate, and bound to the approved disposable workbook. APK SHA-256 `e68f8aee7f66b2ed63a0056e743807721ad4da9aeebfd6ab5ade90de9b86ea63`. The signed artifact stayed in owner-only Drive and was kept out of CI. The repair deliberately trades additional exact reads for safe revision reconciliation. Live timing, recovery on the existing handset installation, and full foreground acceptance remain unverified. Preserve the installed acceptance app data when resuming so the saved intent remains available.

## R98 v88 live partial pass and v89 publication repair

Version 88 preserved the authenticated session and reused the eight existing staged grids. In the live run, the first RAW write committed at a reported revision of 18, and revision 19 appeared while the metadata GET was being read back. The app stopped at chunk 1 of 122 with the pointer still blank. The run made 170 GETs and one POST, including 126 literal read requests and 5 metadata requests, in 189,329 ms. Pacing wait was 150,430 ms, and the recorded requests had zero HTTP failures. A read-only check found the first staged header, all eight hidden grid IDs, a blank pointer, and unchanged synthetic manual text, formula and note. No live writes were performed during the repair.

Version 88 scanned all 122 unused ranges before its first POST. Version 89 reconciles monotonic metadata movement with bounded read-only retries and keeps the original plan fingerprint. The saved v88 one-chunk pending entry is accepted only after exact Sheets readback. New pending entries cover an entire bounded batch and required readback checks every range. Ambiguous writes remain pending. A 429 disarms the rejected batch and uses the shared quota window.

Publication checks blank destinations and the old pointer one bounded group at a time. Batches contain up to four data chunks, 45,000 cells, and a 1.8 MB maximum RAW request. Before the standalone pointer write, the app reads the full literal source, all staged and retained ranges, and the current pointer under stable observed revisions. The pointer and complete publication are checked after the write. Grouped reads bind each response block to its exact sheet ID and start row. The app keeps separate Sheets read and write pacing, each 1,100 ms apart, and observes Drive revisions on a separate 250 ms lane. That preserves the Sheets quota pacing when independent Drive reads are interleaved. [Sheets usage limits](https://developers.google.com/workspace/sheets/api/limits)

Android 14 run `47992807498`, job `147228858177`, passed all 16 instrumentation tests at commit `0bba057102ac71c2745a39cd7eb757f2abfdf355` and tree `888cfb2a9605ec4df6c4da2519d8886768ae5e77`. The 17 acceptance JVM tests, 48 offline Java assertions, and 10 Python tests passed. The Downloads readback matched the Android export byte for byte. Python and Java matched across 177 RAW chunks, both pointers, both plan fingerprints and the private journal state and checksum. [Android run](https://github.com/HmoobGod/BFRevivedSync/actions/runs/47992807498) · [GitHub evidence](https://github.com/HmoobGod/BFRevivedSync/actions/runs/47992807498/artifacts/16138083559) · [Drive evidence](https://drive.google.com/file/d/1X8rD5NIuWHCjTnUHxQfx4szeCtuAcfpw/view)

The full-size Android fixture used 4,079 synthetic copies, eight grids with the observed live dimensions and all 122 data chunks. It replayed a legacy committed write, confirmed a later batch whose acknowledgement was lost, recovered from HTTP 429 and tolerated delayed and coalesced Drive revisions. It used 3 literal reads before the next POST, 146 literal reads and 36 POST attempts across publication and recovery, and 4,992 ms inside the simulated publication benchmark. It published the pointer only after all 122 ranges had passed exact verification and made zero writes on completed replay. The foreground Sync All regression also preserved the old pointer after same-version source interference and made zero writes on unchanged input. The synthetic transport does not measure live network or pacing time. The existing exclusive-writer requirement applies because the Google APIs used here do not supply an atomic cross-client compare-and-set for this protocol.

The evidence ZIP SHA-256 is `f6bc8efb9d27122ac43078b9e41dd035adf0d1c8475c0373c587c63b5e314600`. The exact source ZIP SHA-256 is `b17b3c8f725e7ecb276e57d382e2a215d6eaf25ba3fb6b9e913dc23f54f3ffff`. The CI diagnostic, instrumentation and unsigned release APK hashes are in the evidence ZIP. The v89 private acceptance APK was built locally from the tested source and verified as `com.hmoobgod.bfrevivedsync.acceptance`, version code 89, signed with the v88 acceptance certificate. The APK SHA-256 is `1beb63d02a7b3f4d0c8bd78da11497737a3cecdb99c4de20bab18d35401cf96e`. The build is scoped to the approved disposable workbook and stays in owner-only Drive. Authenticated v89 publication and live timing remain pending. Owner testing remains paused.
