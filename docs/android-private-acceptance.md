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
