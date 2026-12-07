# R96 Android sync and AI inventory

The development branch is `r96-android-sync`. The R95 Android candidate `a5569d598afc409bb53ab2adbae3ae9c5c6f60dd`, verified R95 emulator checkpoint, and original offline AI branch `5922cde8b4f6c96b0d3d1f483412136ad16df6b1` are recovery points. R96 uses version 85 with the diagnostic package `com.hmoobgod.bfrevivedsync.diagnostic` for instrumentation.

## Automated acceptance

The Android test loads a synthetic My Summoner profile in the app WebView, taps Sync All and approves the normal review. A test-only authorization fixture opens an in-process HTTPS connection. The production client builds requests, parses literal GridData, prepares revision-checked appends, handles receipts and publishes the current and historical roster. The emulator blocks external traffic from application UIDs.

The replay covers initial capture of 256 copies, an unchanged sync with zero POSTs, a one-field delta, committed data with a conflicting readback, an interruption before commit, explicit Retry-After recovery, a removed copy and a signed-out game response. Existing Android methods separately cover game HTTP 429, persistent session cookies, cleanup and offline navigation.

The first run completed the initial upload and roster write using 23 simulated GETs and 3 POSTs. The fixture's Items document lacked the normal persistent Items link, so the next tap stopped before review. The updated fixture includes the link. The production projection change eliminates one early Drive revision read. The exact cached roster path still checks the current revision and the write path checks the expected revision before publishing. [First R96 test](https://github.com/HmoobGod/BFRevivedSync/actions/runs/47885943330)

The second run passed the integrated Android sync, produced the eight-table fixture with 255 current copies and one historical copy, and reduced initial GETs from 23 to 22 with three POSTs. A separate expiry test exposed a race when the normal page-loaded message replaced a fast HTTP 401 error. The app now retains the capture failure for that navigation. The fixture makes the 401 arrive during page loading. [Integrated run and failure evidence](https://github.com/HmoobGod/BFRevivedSync/actions/runs/47886981780)

An earlier full replay was blocked by an ANR from the disposable emulator's stock launcher before the app reached the foreground. The runner now resets the launcher on the test guest and opens the diagnostic activity explicitly. The test client waits for the first blocked navigation to complete before intercepting the synthetic home URL. The helper collects ANR state when an assertion fails. [Runner failure evidence](https://github.com/HmoobGod/BFRevivedSync/actions/runs/47888124105/artifacts/16092146168)

The final Android 14 run passed all nine instrumentation methods and staged all eight tables from the Android-generated JSON. The offline publisher verified 13 RAW chunks and one pointer write. An unchanged publisher restart made zero writes. The APKs built and installed using debug signing. The artifact contains exact source, APKs, SHA-256 checks, logs, seven screenshots, and the synthetic JSON fixture. [Verified run](https://github.com/HmoobGod/BFRevivedSync/actions/runs/47891745454) · [Verified artifact](https://github.com/HmoobGod/BFRevivedSync/actions/runs/47891745454/artifacts/16093265524)

| Android test phase | Wall time | Simulated GETs | Simulated POSTs | App PSS |
| --- | ---: | ---: | ---: | ---: |
| First sync, 256 copies | 5,023 ms | 22 | 3 | 136,268 KiB |
| Unchanged sync | 2,267 ms | 10 | 0 | 96,739 KiB |
| One changed field | 3,031 ms | 22 | 2 | 99,059 KiB |
| AI projection, 255 current copies | 585 ms | 0 | 0 | 99,299 KiB |

The app-process memory values are samples. Wall time includes UI interaction. Requests went to the in-process fixture and used a simulated pacing clock, so these timings describe the emulator run.

## Private AI export

From Collection, select **Export AI inventory** after a verified Sync All. The app prepares a bounded JSON export from the account-scoped local index and matching owned-copy manifest. The document picker lets the user choose where it is saved. The JSON includes eight tables, including 68-column unit builds, SP, Imps, Omni boosts, explicit sphere slot assignments, sphere availability evidence, squads and leaders. Unit details retains historical copies with distinct states. Fields are labeled by the latest evidence the ledger has, and absent values remain unknown. Use the export as a saved snapshot of recorded observations.

The workflow feeds an Android-generated synthetic JSON file into the original Python staged publisher. The staging fixture reserves inactive grids, verifies RAW literal chunk readback, publishes the pointer last and checks an unchanged restart. The existing spreadsheet roster continues to use the existing verified R95 protocol. AI generation publication remains offline.

## Java publisher investigation

The existing Java table projection and JSON streaming now run in Android. The README under offline/ai describes the original R95 prototype. The Python publisher remains the reference for Java porting. The first compatible Java publication layer should consume immutable plans with the same canonical JSON fingerprints and compare those bytes against Python fixtures. Its receipt should durably record the intent before each POST, verify exact literal readback and revisions at each boundary, and publish the pointer only after a full generation check. Preserve the existing rejection semantics for 429 and an unresolved intent. The Java transport already has literal grid reads and revision probes, which can be reused. Workbook ownership, active generation overlap, strict readback and exclusive writer behavior must be verified before a live adapter can be enabled.

## Private authenticated Android

The selected Work workspace has no Android SDK, ADB or KVM device. Standard GitHub-hosted jobs use fresh virtual machines and the workflow uses only synthetic accounts. A persistent private Android Virtual Device can retain profile state and the normal My Summoner session. The diagnostic Android OAuth client needs its own package and stable test certificate registration. Google authorization should use the app's existing supported authorization flow. Keep the AVD and any snapshots in that private environment. This checkpoint used local test authorization and simulated Sheets only. [GitHub-hosted runners](https://docs.github.com/en/actions/how-tos/write-workflows/choose-where-workflows-run/choose-the-runner-for-a-job) · [Android snapshots](https://developer.android.com/studio/run/emulator-snapshots) · [Google Android sign-in](https://developers.google.com/identity/siwg/best-practices)
