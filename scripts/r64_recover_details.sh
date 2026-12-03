#!/usr/bin/env bash
# Offline archive replay using the same JS and Java schemas as the Android app.
set -euo pipefail
umask 077
[[ $# == 2 && ! -e $2 && ! -L $2 ]] || { echo 'Usage: bash scripts/r64_recover_details.sh PRIVATE_ARCHIVE NEW_JSON_OUTPUT' >&2; exit 1; }
root=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd)
work=$(mktemp -d); trap 'rm -rf -- "$work"' EXIT
unzip -q "$root/vendor/bf-revived-sync-r01-addon.zip" -d "$work/vendor"
mkdir "$work/classes"
javac --release 8 -sourcepath "$root/app/src/main/java:$work/vendor/bf-sync-r01/src" -d "$work/classes" "$root/scripts/R64HistoricalDetailExport.java"
node "$root/scripts/r64_recover_details.cjs" "$1" > "$work/fields.tsv"
java -cp "$work/classes" com.hmoobgod.bfrevivedsync.R64HistoricalDetailExport < "$work/fields.tsv" > "$work/output.json"
# Exclusive output, preserving all source bytes and existing files.
(set -o noclobber; cat "$work/output.json" > "$2")
