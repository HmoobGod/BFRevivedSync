#!/usr/bin/env bash
# Run on the owner's PC (Git Bash on Windows). No credentials in arguments or output.
set +x
set -euo pipefail
umask 077
unset GH_DEBUG
repo=github.com/HmoobGod/BFRevivedSync
envname=owner-signing
alias=bf-revived-sync
keydir="$HOME/.bf-revived-sync-signing"
key="$keydir/owner.p12"
pin="$keydir/certificate.sha256"
fail(){ printf '%s\n' "$1" >&2; exit 1; }
[[ $# == 1 ]] || fail 'Usage: bash owner-signing-setup.sh init|fingerprints|configure-ci'
mode=$1
case "$mode" in init|fingerprints|configure-ci) ;; *) fail 'Unknown mode';; esac
command -v keytool >/dev/null || fail 'JDK keytool is required (Java 17 recommended).'
[[ -t 0 ]] || fail 'Run interactively in a local terminal; never pipe passwords.'
[[ ! -L "$keydir" && ! -L "$key" && ! -L "$pin" ]] || fail 'Refusing a symbolic-link key location.'
if [[ $mode == init ]]; then
  [[ ! -e "$keydir" ]] || fail 'Key directory already exists. Use fingerprints; never regenerate a release key.'
else
  [[ -f "$key" && -f "$pin" ]] || fail 'Existing key and pin required. Recover the original backup; do not generate a replacement.'
fi
read -r -s -p 'Keystore password (at least 12 characters): ' password; printf '\n'
[[ ${#password} -ge 12 ]] || fail 'Password too short.'
if [[ $mode == init ]]; then
  read -r -s -p 'Confirm password: ' confirm; printf '\n'
  [[ "$password" == "$confirm" ]] || fail 'Passwords differ.'
  unset confirm
  mkdir -m 700 -- "$keydir" || fail 'Key location already exists or cannot be created.'
  work=$(mktemp -d "$keydir/.init.XXXXXXXX")
else
  work=$(mktemp -d)
fi
trap 'unset password; rm -rf -- "$work"' EXIT
kt(){ BF_LOCAL_KEY_PASSWORD="$password" keytool "$@"; }
if [[ $mode == init ]]; then
  kt -genkeypair -keystore "$work/owner.p12" -storetype PKCS12 -alias "$alias" -keyalg RSA -keysize 3072 -validity 10000 -dname 'CN=BF Revived Sync Owner' -storepass:env BF_LOCAL_KEY_PASSWORD -keypass:env BF_LOCAL_KEY_PASSWORD >/dev/null
  target="$work/owner.p12"
else
  target="$key"
fi
kt -exportcert -keystore "$target" -storetype PKCS12 -alias "$alias" -storepass:env BF_LOCAL_KEY_PASSWORD -file "$work/cert.der" >/dev/null
sha256=$(sha256sum "$work/cert.der" | awk '{print $1}')
sha1=$(sha1sum "$work/cert.der" | awk '{print $1}')
[[ $sha256 =~ ^[0-9a-f]{64}$ && $sha1 =~ ^[0-9a-f]{40}$ ]] || fail 'Invalid fingerprint.'
if [[ $mode == init ]]; then
  printf '%s\n' "$sha256" > "$work/certificate.sha256"
  mv -- "$target" "$key"
  mv -- "$work/certificate.sha256" "$pin"
  chmod 600 "$key" "$pin"
else
  [[ $(cat "$pin") == "$sha256" ]] || fail 'Local certificate pin mismatch. No remote changes.'
fi
printf 'Package: com.hmoobgod.bfrevivedsync\nSHA-1: %s\nSHA-256: %s\n' "$(printf '%s' "$sha1" | sed 's/../&:/g;s/:$//' | tr '[:lower:]' '[:upper:]')" "$sha256"
if [[ $mode != configure-ci ]]; then
  printf 'Keep the encrypted keystore and certificate.sha256 backed up privately at %s. No upload performed.\n' "$keydir"
  exit 0
fi
command -v gh >/dev/null || fail 'GitHub CLI is required for optional CI setup.'
# Require the owner to create a main-only protected deployment environment first.
api(){ gh api --hostname github.com "$@"; }
base=repos/HmoobGod/BFRevivedSync/environments/owner-signing
[[ $(api "$base" --jq '.deployment_branch_policy.custom_branch_policies') == true ]] || fail 'Configure owner-signing with selected branches and tags first.'
[[ $(api "$base/deployment-branch-policies" --paginate --jq '.branch_policies[] | [.name,.type] | @tsv') == $'main\tbranch' ]] || fail 'Require exactly the main branch, no tag or wildcard rules.'
remote=$(gh variable list --repo "$repo" --env "$envname" --json name,value --jq '.[] | select(.name=="BF_SIGNING_CERT_SHA256") | .value')
existing=$(gh secret list --repo "$repo" --env "$envname" --json name --jq '.[].name')
if [[ -n "$remote" ]]; then
  [[ "$remote" == "$sha256" ]] || fail 'Remote certificate pin differs; refusing to replace the signing identity.'
elif grep -q '^BF_SIGNING_' <<< "$existing"; then
  fail 'Existing signing secrets have no environment pin. Inspect manually; no changes made.'
fi
printf 'Optional: store the encrypted keystore and signing passwords as GitHub environment secrets in %s, environment %s. GitHub Actions can then sign future builds. Keep your local backup.\n' "$repo" "$envname"
read -r -p 'Type UPLOAD to authorize this one-time setup: ' choice
[[ "$choice" == UPLOAD ]] || fail 'Canceled; no remote changes.'
# Pin first: interrupted setup can only be resumed with this same key. Never print secret values.
printf '%s' "$sha256" | gh variable set BF_SIGNING_CERT_SHA256 --repo "$repo" --env "$envname"
secret(){ gh secret set "$1" --repo "$repo" --env "$envname"; }
base64 < "$key" | tr -d '\r\n' | secret BF_SIGNING_KEY_B64
printf '%s' "$password" | secret BF_SIGNING_STORE_PASSWORD
printf '%s' "$password" | secret BF_SIGNING_KEY_PASSWORD
printf '%s' "$alias" | secret BF_SIGNING_ALIAS
[[ $(gh variable get BF_SIGNING_CERT_SHA256 --repo "$repo" --env "$envname") == "$sha256" ]] || fail 'Remote pin readback failed.'
verified=$(gh secret list --repo "$repo" --env "$envname" --json name --jq '.[].name')
for name in BF_SIGNING_KEY_B64 BF_SIGNING_STORE_PASSWORD BF_SIGNING_KEY_PASSWORD BF_SIGNING_ALIAS; do grep -Fxq "$name" <<< "$verified" || fail 'Secret name readback failed.'; done
printf 'CI configuration names and public pin verified. Secret contents are not readable; a signed CI build must verify the certificate.\n'
