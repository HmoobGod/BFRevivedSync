#!/usr/bin/env bash
# Synthetic tools and disposable fixture archive; no owner key or Android device.
set -euo pipefail
here=$(cd "$(dirname "$0")/.." && pwd)
w=$(mktemp -d); trap 'rm -rf "$w"' EXIT
export HOME="$w/home" PATH="$w/bin:$PATH"
export PIN=c33d2816016ba06749a7538ff639793115f2dd521f3e5015853c703c3ce0c5f7
export PACKAGE="package: name='com.hmoobgod.bfrevivedsync' versionCode='49' versionName='0.49-sphere-wearers'"
keydir="$HOME/.bf-revived-sync-signing"; mkdir -p "$keydir" "$w/bin"
printf 'synthetic only' > "$keydir/owner.p12"; printf '%s\n' "$PIN" > "$keydir/certificate.sha256"
cat > "$w/bin/aapt" <<'MOCK'
#!/bin/bash
if [[ ${BAD_PACKAGE:-} == 1 ]]; then echo "package: name='other' versionCode='49' versionName='x'"; else echo "$PACKAGE extra='native'"; fi
MOCK
cat > "$w/bin/zipalign" <<'MOCK'
#!/bin/bash
if [[ $1 == -f ]]; then cp "$3" "$4"; else [[ ${BAD_ALIGN:-} != 1 ]]; fi
MOCK
cat > "$w/bin/apksigner" <<'MOCK'
#!/bin/bash
set -eu
case $1 in
 sign)
  if [[ $2 == --help ]]; then
    if [[ ${LEGACY:-} == 1 ]]; then echo 'legacy'; else echo '--ks-key-alias --v2-signing-enabled'; fi
    exit 0
  fi
  [[ $2 == --v2-signing-enabled && $3 == true && ${SIGN_FAIL:-} != 1 ]]
  while [[ $1 != --out ]]; do shift; done; printf signed > "$2";;
 verify)
  if [[ $2 != --verbose ]]; then [[ ${ALREADY_SIGNED:-} == 1 ]]; exit; fi
  [[ ${VERIFY_FAIL:-} != 1 ]]
  echo "Verified using v2 scheme (APK Signature Scheme v2): ${V2:-true}"
  echo "Signer #1 certificate SHA-256 digest: ${ACTUAL_PIN:-$PIN}"
  echo 'Signer #1 certificate SHA-1 digest: 1111111111111111111111111111111111111111'
  if [[ ${MULTI:-} == 1 ]]; then echo "Signer #2 certificate SHA-256 digest: $PIN"; fi;;
 *) exit 1;;
esac
exit 0
MOCK
chmod +x "$w/bin/"*
commit=$(printf '%040d' 3); apksha=$(printf unsigned | sha256sum | awk '{print $1}'); export commit apksha
archive="$w/fixture.zip"
fixture(){ python - "$archive" "$1" <<'PY'
import os, sys, zipfile, warnings
warnings.filterwarnings('ignore',category=UserWarning)
with zipfile.ZipFile(sys.argv[1],'w') as z:
    z.writestr('BF-Revived-Sync-UNSIGNED.apk', b'unsigned')
    z.writestr('SOURCE_COMMIT.txt', ('wrong' if sys.argv[2]=='commit' else os.environ['commit'])+'\n')
    z.writestr('SHA256SUMS.txt',os.environ['apksha']+'  BF-Revived-Sync-UNSIGNED.apk\n')
    z.writestr('PACKAGE.txt',(os.environ['PACKAGE'] if sys.argv[2]!='package' else os.environ['PACKAGE'].replace("'49'","'50'"))+" extra='desktop'\n")
    if sys.argv[2]=='duplicate': z.writestr('PACKAGE.txt','duplicate')
    if sys.argv[2]=='extra': z.writestr('../escape','bad')
PY
 archive_sha=$(sha256sum "$archive" | awk '{print $1}'); }
output="$HOME/.bf-revived-sync-updates/$commit"
n=0; check(){ "$@"; n=$((n+1)); }
run(){ bash "$here/scripts/bf-update" "$archive" "$commit" "$archive_sha" "$apksha"; }
reject(){ if run >/dev/null 2>&1; then echo 'unexpected success'; exit 1; fi; [[ ! -e $output ]]; [[ -z $(find "$HOME/.bf-revived-sync-updates" -name '.input.*' -print 2>/dev/null || true) ]]; n=$((n+1)); }
fixture ok
run >/dev/null
check test -f "$output/BF-Revived-Sync-SIGNED.apk"
check grep -q "CERT_SHA256=$PIN" "$output/PUBLIC-SIGNING-RECEIPT.txt"
check test ! -e "$output/aligned.apk"
if run >/dev/null 2>&1; then exit 1; fi
check test -f "$output/BF-Revived-Sync-SIGNED.apk"
rm -r "$output"
for v in BAD_PACKAGE ALREADY_SIGNED SIGN_FAIL VERIFY_FAIL BAD_ALIGN MULTI LEGACY; do export "$v=1"; reject; unset "$v"; done
export V2=false; reject; unset V2
export ACTUAL_PIN=$(printf '%064d' 9); reject; unset ACTUAL_PIN
for v in duplicate extra commit package; do fixture "$v"; reject; done
fixture ok
saved=$archive_sha; archive_sha=$(printf '%064d' 7); reject; archive_sha=$saved
printf wrong > "$keydir/certificate.sha256"; reject; printf '%s\n' "$PIN" > "$keydir/certificate.sha256"
mv "$keydir/owner.p12" "$w/key"; reject
printf '%s/%s mocked Termux update checks PASS\n' "$n" "$n"
