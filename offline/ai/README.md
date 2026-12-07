# Offline AI-readable projection (R95 base)

This development-only Java prototype reuses the exact R80 latest-field index and R86/R88 membership and roster validation. It does not contact Google or the game, write a spreadsheet, or build a new APK. The R95 release candidate remains unchanged. The only main-source change on this separate branch is a read-only visitor and membership availability check.

Output: metadata (scope, complete manifest hash/time, roster digest, stage comparisons), current roster (one row per owned copy), unit details (28 explicit field slots per copy), equipment (explicit slot association only), squads (deck/number/position and copy ID), sphere catalog (latest recorded fields). All values are strings; IDs are not converted to numbers. Unknown, invalid, conflicting, and explicitly last-recorded empty are separate states. Names are joined by stable IDs. Squad/sphere category membership is not complete; do not use these tables to infer removal, free equipment, or active squad. A field's timestamp is its last recorded change in the ledger, not necessarily the last time the game returned it. A leader observed at a different time from its slot copy is not attached automatically. The roster comparison does not verify all detail fields or substitute for remote proof. Never use PRE_APPEND_ONLY as final revision verification.

Run from repository root with JDK 17+:

```sh
bash offline/ai/test.sh
```

Before production: verify R95 on device, establish actual latest-field coverage, add bounded RAW publication/readback with ownership and revision guards in the existing tracker, independently verify the resulting tables. Do not overwrite manual tabs or add a duplicate workbook. This prototype has no publication adapter or user-facing export yet.

## Wide build and export extension

`AiBuildView.build` retains the six prior tables and adds `Unit builds` (68 columns) and `Sphere availability`. The long-form `Unit details` remains the field provenance join; wide slot fields are last recorded, not current proof. `AiExport.write` streams deterministic UTF-8 JSON, all cells strings, sorted table names, bounded to 32 MiB and 2 million cells; callers must discard partial streams on failure. `AiExport.save` publishes a completed local file by hard link without overwriting an existing file; filesystems without hard-link support fail closed. Exports are private account data when built from real records. Do not import JSON cells as numeric/formula values. No CSV conversion is provided. `PUBLICATION.md` describes a future staged RAW adapter and its safeguards, not an implemented writer.
