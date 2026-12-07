# R97 Android staged publication

The diagnostic APK uses version 86 and the existing debug package `com.hmoobgod.bfrevivedsync.diagnostic`. R95 remains the release candidate. R96 remains the recovery point for the verified sync and export UI.

The Android Java planner consumes the eight verified AI tables and the exact workbook grid allocation. It uses the offline Python protocol's compact UTF-8 JSON, SHA-256 fingerprints, bounded RAW requests, inactive generation ownership and literal readback. The publisher keeps a checksummed journal in Android app-private no-backup storage. Each write has a durable pending record, and the publisher changes the active pointer only after exact readback of all staged data. The Java publisher currently has a synthetic backend and is separate from the existing tracker publishing route.

The Android test uses the system document picker with the export created by Sync All. CI compares the bytes saved in Downloads against the in-app export and uses that saved document as the Python oracle input. A second parity fixture rotates an active generation with 5,000 synthetic copies, 68 build columns, 140,000 detail history rows, and literal values containing emoji, formula-like prefixes, quotes, backslashes, and control characters.

The private Work environment has no Android emulator, ADB, or KVM device. GitHub Actions supplies the temporary Android 14 environment for synthetic tests. A private Google Play Android Virtual Device with persistent storage and a fixed diagnostic signing certificate is a possible later test host. Interactive My Summoner and Google OAuth remain unverified on Android. CI uses no live credentials, and the live tracker and game account were untouched.

## Checkpoint while Android verification is queued

The candidate commit is `441d973af43151882a08035aa4b66c146ad01a3c`, tree `ae4ed83c66ff230768c7e64af9ff10343fa2c457`. GitHub accepted the end-to-end runs `47900004074` and `47900960055`. Device verification of the repaired picker readback and file journal is pending.

Earlier Android 14 run `47898609938`, attempt 2, built and installed both debug APKs, reached the real Downloads picker, and displayed the app's save confirmation. It replayed 160 backend and 38 journal interruption boundaries. Its filename readback harness and typed-cell fixture then failed, so this is partial emulator evidence. [Earlier run](https://github.com/HmoobGod/BFRevivedSync/actions/runs/47898609938)

The Android-compatible Java planner, run on a local JVM with the Android 14 JSON reader, matched every Python byte for 13 RAW chunks from the verified R96 Android export and 164 RAW chunks from the 5,000-copy rotation fixture. Both pointers and both fingerprints matched. The offline Python suite passed 10/10 and the reused offline Java suites passed 48 assertions.

The progress bundle contains the exact candidate source, the earlier run's debug APKs and exact source, checksums, device logs and screenshots, and the host Java parity receipts. Its SHA256 is `8a8b8369d85b57002dd7a759c003a04d491a3bcadb2d8e4c64b47a43e71e1d2c`. The current candidate must complete the Android run before promotion. [Progress bundle](https://drive.google.com/file/d/14F1TgsuarJjER4nMTOIVoiDg2ZSQnDoQ/view) · [Latest run](https://github.com/HmoobGod/BFRevivedSync/actions/runs/47900960055)

R95 candidate `a5569d598afc409bb53ab2adbae3ae9c5c6f60dd` and R96 tested commit `de202d0300f055d5d45b76051efa5c2342a94bbe` remain recovery points. R96 run `47891745454` passed 9/9 on Android 14. [R96 Drive evidence](https://drive.google.com/file/d/14myaN_n7N1wiGqlCbmZx0wBnQutNFk1w/view)

## Verified R97 Android 14 baseline

- Tested source commit `08fa971dbd9861d0987651195fdf1877765a2787` and tree `955f54f526e2405b976d2ed291398f1df6d6e58a`.
- GitHub run `47904637685`, job `146925970256`, passed 10 Android instrumentation tests. The prior dependency 429 stopped before Android compilation. CI now writes the long-lived branch's Gradle cache, uses Google's Maven Central mirror and retries transient download errors with bounded delays. [Successful run](https://github.com/HmoobGod/BFRevivedSync/actions/runs/47904637685)
- ADB pulled the exact system Downloads file, `BF Revived inventory.json`, and compared it with the instrumented readback. Eight tables, 255 current copies, one historical copy, 550,841 bytes and SHA256 `16ce7e6caf743a614c3398eab97988a63972088065f5adfe3670de1b337211de`.
- Python matched all 177 Java RAW chunks, two pointers, two plan fingerprints and the Android no-backup journal state and checksum. The suite covered 160 backend and 38 journal interruption boundaries and verified that completed replay performs no write.
- Synthetic foreground timing. Initial 256-copy sync took 4,443 ms with 22 GETs and 3 POSTs. Unchanged sync took 2,300 ms with 10 GETs and 0 POSTs. Incremental ledger sync took 3,555 ms with 22 GETs and 2 POSTs. The 5,000-copy Java stage plan took 3,059 ms with a 117,147 KiB post-plan app PSS sample. These are disposable emulator measurements.
- Artifact `16098002047`, archive SHA256 `2b2bb7602a07e9e94ec95ca99b8791aac1ea06498079bed9ec94dbddd1830e25`. App APK SHA256 `d016db8bfb2580ee5dc148280bea268b70c9d5f22fa9918f2af36e67769c40eb`. Test APK SHA256 `b2a349a33a818789736e7e9b8334ac0479d5621dc69e6751b5863daef31a7dcf`. Exact source archive SHA256 `845b5b75d34500677301541500dd4d7fc172d590608b8997f13c3f6d9158ff3f`. [Drive evidence](https://drive.google.com/file/d/1qVrReCBZV3SNkG4ec4tzkcp-6aLaFqOT/view)
- R95 remains the release candidate. R96 remains available as the previous verified baseline. R97 is the new verified synthetic Android baseline. The live tracker and game account stayed untouched.
