# BF Revived Sync releases

The first stable build is 1.0.0 (R276, Android code 112). Keep the R275 signed APK and prior checkpoints. An older package cannot normally install over a higher Android version code. Ship corrections with a new code.

* Use a patch release for fixes or compatibility, a minor release for new functionality, and a major release for breaking changes. Increase the Android version code for every distributed build.
* Keep development fixtures separate. Distribute explicitly requested beta builds privately. Only verified stable releases belong on the stable-releases branch.
* After a game patch, check official notices and public My Summoner and BF Companion changes. Recheck login, coverage, catalogs, changed and unchanged publication, protected snapshots and manual tracker cells. Never infer removals from missing fields.
* Update installed release notes, build identifiers and tests together. Run capture, publication, Android and offline emulator checks. Verify the original signing certificate, package, permissions, version and checksum after Drive download.
* Store BF-Revived-Sync-R<number>.apk in the private Current APK folder. Publish releases/stable.txt on stable-releases only after delivery verification. Include the signed SHA-256 in the release record. Never publish the APK, folder IDs, account data, keys or credentials.
* The feed has seven newline-terminated lines for package, stable channel, Android version code, semantic version, internal revision, ISO date and plain text notes. Update checks read only this public file. Android checks the installed app signature during upgrades. No automatic installation.
* Review the local report before copying. It contains versions, sync state, counts, times and fixed outcome labels. It does not include raw errors or inventory.
