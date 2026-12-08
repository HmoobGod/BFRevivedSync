# R98 v89 production candidate

The owner accepted foreground Sync All and its unchanged repeat on the disposable workbook. The first run published all eight AI tables for 4,079 owned copies and 83,902 matched fields in 532,164 ms with 757 GETs, 35 POSTs and zero failed HTTP requests. The unchanged run verified those tables in 137,903 ms with 143 GETs, zero POSTs and zero failed HTTP requests. Independent readback confirmed the same pointer, all eight existing grid references, unchanged ledger membership and manual sentinels. The app supplied full literal readback. The independent check covered pointer metadata and bounded samples. The owner-only master holds the checkpoint replies `doco.kgRgRMbnKkxOkDJAVjlc3w` and `doco.LepfccBNWu3KrjyeQxhhAQ`. [Drive master](https://drive.google.com/file/d/1Fh9HylOp2qOtYQ_RQxkNdSRhtClb7I-d/view)

## Exact production signing input

| Item | Verified value |
| --- | --- |
| Tested source | `0bba057102ac71c2745a39cd7eb757f2abfdf355` |
| Source tree | `888cfb2a9605ec4df6c4da2519d8886768ae5e77` |
| Android 14 instrumentation | Run 47992807498, 16 passed |
| Canonical package | `com.hmoobgod.bfrevivedsync` |
| Version | 89, `0.89-batched-publication` |
| Canonical unsigned APK SHA-256 | `deefc995dd8ba570116f80c0ec6c8a079af4eb6c7807619dccc2ad8fae8dd528` |
| Existing production certificate SHA-256 | `c33d2816016ba06749a7538ff639793115f2dd521f3e5015853c703c3ce0c5f7` |
| Existing production OAuth certificate SHA-1 | `2405a4916631a10a2c280283811ab301d7b3a134` |

The APK is the checked, aligned unsigned release binary retained in the exact-source Android run. Foreground live acceptance used the separate acceptance package. Final production signature and installation remain owner-controlled. The unsigned APK, local signer and pinned launcher do not contain signing keys. [Exact Android artifact](https://github.com/HmoobGod/BFRevivedSync/actions/runs/47992807498/artifacts/16138083559)

When approving production signing, extract the kit and run `bash SIGN-R98-V89.sh` in the existing owner-local signing setup. The launcher verifies the original production certificate pin and the verified source and APK hashes, then uses the existing interactive signer. Compare its public receipt to the values above. An in-place Android upgrade requires the same canonical signing identity and an installed version code below 89. Preserve the production app's data and signed fallback. Keep the private acceptance installation and its workbook separate.

## Production tracker migration plan

Production writes require explicit authorization. Before approval, use read-only access to inspect the designated workbook identity, literal ledger header, current membership, active roster and any manual sentinel text, formula and notes. Record the existing revision, managed grid identities and a protected rollback snapshot of existing managed data. Do not import inventory from the disposable workbook. Use the canonical app's existing Android OAuth registration and the exact `drive.file` grant. `Check Sheets` establishes the per-file grant and verifies the ledger header without uploading data.

The stage protocol expects workbook developer metadata `bf_revived_ai_workbook=foreground-v1` at spreadsheet scope with `DOCUMENT` visibility. It also expects a visible 1 × 1 grid named `BF AI Pointer` and one sheet-scoped `DOCUMENT` metadata entry `bf_revived_ai_grid_owner=pointer`. If a change is approved, add a missing pointer and its verified metadata together with the workbook marker in one scoped Sheets batch. Use a free sheet ID. The ledger stays `BF Sync Observations v1` and the app-owned roster stays `BF Sync Current and History v1` with ID 2088 and nine columns. Stop on an ID/title collision, duplicate ownership markers, unknown staged grids, existing manual content at the pointer, an inconsistent roster, or an existing pointer that cannot be verified. Preserve the pointer, stage layouts and manual data. Use a single writer during publication.

Enable AI publication only after the workbook passes preflight. The first approved production Sync All must reuse the ledger, publish the managed roster and all eight AI tables, verify exact literal readback and update the pointer last. Compare membership and manual sentinels with the preflight, then verify an unchanged repeat makes zero writes. A failing run retains the old pointer and durable intents for recovery. Leave background retry off until foreground production acceptance is complete. No production workbook changes were made during preparation.
