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
