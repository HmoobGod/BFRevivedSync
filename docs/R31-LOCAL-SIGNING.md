# R31 — canonical owner-local signing path

R30 application code and version are unchanged. The ordinary regression-gated CI now also compiles the canonical release package, without accessing any signing secrets. CI checks the expected package and that apksigner does not verify it as signed, then uploads a distinctly named unsigned artifact with its SHA-256, source commit and package receipt. This is an input to owner-local signing, NOT an installable or signed release. The existing protected owner-signed workflow remains available if the owner chooses it. No release publishing or automatic installation.

## Windows owner steps (one time)
1. Install free JDK 17, Git Bash, and Android SDK Build Tools 34.0.0 (e.g. via Android Studio SDK Manager). Keep the existing diagnostic app installed. Run the existing scripts/owner-signing-setup.sh init locally in Git Bash only if no original key exists. If it exists, use fingerprints instead. Back up the encrypted key and fingerprint privately; never send them or the password to chat.
2. Obtain the exact CI artifact bf-sync-canonical-UNSIGNED-owner-local. Unzip it into a private working directory. Verify the APK against SHA256SUMS.txt and compare SOURCE_COMMIT.txt with the reviewed commit; independently check the recorded artifact digest on GitHub. Open PowerShell in that directory. The examples assume the default Android Studio SDK path; adjust if yours differs. Do not overwrite an existing signed APK.
3. Check and sign locally (password is prompted by apksigner, not entered into the command). Example PowerShell:
```powershell
$bt = "$env:LOCALAPPDATA\Android\Sdk\build-tools\34.0.0"
Get-FileHash .\BF-Revived-Sync-UNSIGNED.apk -Algorithm SHA256
& "$bt\aapt.exe" dump badging .\BF-Revived-Sync-UNSIGNED.apk | Select-String '^package:'
& "$bt\zipalign.exe" -f 4 .\BF-Revived-Sync-UNSIGNED.apk .\aligned.apk
if ($LASTEXITCODE -ne 0) { throw 'Alignment failed' }
if (Test-Path .\BF-Revived-Sync-SIGNED.apk) { throw 'Signed output exists' }
& "$bt\apksigner.bat" sign --ks "$HOME\.bf-revived-sync-signing\owner.p12" --ks-key-alias bf-revived-sync --out .\BF-Revived-Sync-SIGNED.apk .\aligned.apk
if ($LASTEXITCODE -ne 0) { throw 'Signing failed' }
& "$bt\apksigner.bat" verify --verbose --print-certs .\BF-Revived-Sync-SIGNED.apk
if ($LASTEXITCODE -ne 0) { throw 'Signature verification failed' }
& "$bt\zipalign.exe" -c 4 .\BF-Revived-Sync-SIGNED.apk
if ($LASTEXITCODE -ne 0) { throw 'Alignment verification failed' }
& "$bt\aapt.exe" dump badging .\BF-Revived-Sync-SIGNED.apk | Select-String '^package:'
Get-Content "$HOME\.bf-revived-sync-signing\certificate.sha256"
```
Manually compare the SHA-256 printed by apksigner with the local certificate pin. Verify exactly one signer and package com.hmoobgod.bfrevivedsync. Stop if any mismatch. Do not install an unsigned APK or one signed with a different key. Commands are owner instructions, not proof of an executed local signing operation. The diagnostic package com.hmoobgod.bfrevivedsync.diagnostic is separate; no deletion or migration of its private drafts. Canonical app needs a fresh normal login and reviewed capture.
4. Follow docs/R21.md for the Google Cloud project, Sheets/Drive/Picker APIs, Android OAuth registration for canonical package and permanent key public SHA-1, and test user if applicable. GitHub secrets/environment setup is optional with local signing. Check Sheets, then explicitly approved real captured observations and readback; no synthetic or manual-tab writes.
5. Device acceptance of R29/R30 capture and scroll comparisons is still pending; no unsupported automatic game access or inferred identity. R30 existing diagnostic APK remains usable, no new installation requested until ready.

Google Picker uses a single selected file ID when multiple selection is disabled: https://developers.google.com/workspace/drive/picker/guides/desktop-mobile-picker . Android signing tooling: https://developer.android.com/tools/apksigner . No credentials, actual OAuth grant or live publication in this milestone.
