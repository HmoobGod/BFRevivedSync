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
