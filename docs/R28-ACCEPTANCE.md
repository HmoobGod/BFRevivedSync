# R28 — consolidated acceptance gate (no application changes)

Use the already compiled R27 diagnostic Build 28 (versionCode 23, 0.23-grouped-sync). Source: 547ef05095125c2d4cf95da29fb47bfd0f74cf5c. CI run 46367535064 succeeded. APK SHA-256: 90b3cccefaf88a68acc98e4daf7fd37a8c60733e30ca1831b8726a70ed812b7e. Archive SHA-256: 95843d6aafd12de9b7dd62595eb0c3a7e42880373e2745867df9e9cb110664d1. Preserve the 968 application checks from that run and 55 historical signing checks. No new APK or extraction assumptions.

## Stage A: actual device collection
1. Install Build 28 over the existing diagnostic app. If signature conflict, stop; do not uninstall or clear data.
2. Open My Summoner, sign in normally if needed, select the Spheres tab. Press Capture category. Confirm the same intended account if asked to resume drafts. Select the actual category/tab if asked.
3. Review readable/unresolved counts and actual labels against the displayed page. Keep draft only if the observations are correct. Numeric text alone is not a confirmed quantity. If a report appears, copy its structural summary and stop this stage. Do not repeat successful unit capture.
4. If step 3 succeeds, open one sphere normally and press Capture category while the detail is open. Compare name and explicit quantity if present; omit unknown quantities. If unsupported, report the result rather than opening all items.
5. Capture one different Items tab and one populated Squads tab only after the prior relevant capture succeeds. Review saved drafts and reopen the app once to confirm persistence. Do not confuse visible row counts with inventory totals.
6. If a normally opened unit detail is captured in a fresh eligible guided session, check equipped_sphere_names against the dedicated equipped panel, not recommendations. Previously captured units need not be recaptured for this acceptance.

Record success/failure and counts, no private credentials, session URLs or token values. The public catalog import is optional and can be tested separately if the device captures usable names. No unattended game requests or inferred ownership.

## Stage B: permanent signing and scoped OAuth
Follow docs/R21.md and docs/SIGNING.md. Create or reuse the original private owner signing key locally (never share key/password in chat). Register Android OAuth client for com.hmoobgod.bfrevivedsync and the public SHA-1 of the permanent key, enable Sheets/Drive/Picker APIs and configure the owner test user if required. Optional CI environment configuration is owner-controlled. Sign the exact reviewed main using Owner signed Android build and expected_sha. The diagnostic and canonical packages are separate; keep the diagnostic app intact. The protected environment and actual credentials cannot be verified through public repository reads.

## Stage C: authorized publication
In the canonical signed app, use Check Sheets to select the existing designated tracker through Google Picker. Verify the existing sync-tab header. Use actual reviewed captured observations only. Sync All captured should append provisional rows only to BF Sync Observations v1, read back exact rows, and report success or specific failure. Retry the same immutable drafts once after a confirmed success; no additional append should occur. Do not write synthetic rows, modify manual tabs, or mark provisional records as authoritative. A connector-side header read is not Android authorization or proof of a write.

No confirmed supported unattended API or permanent owned-copy identity. Full automatic live Sync All remains blocked until access and identities can be established. Do not extend speculative parsing before the acceptance result.
