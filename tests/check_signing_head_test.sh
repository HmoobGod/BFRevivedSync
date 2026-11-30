#!/usr/bin/env bash
set -euo pipefail
script=$(cd "$(dirname "$0")/../scripts" && pwd)/check-signing-head.sh
work=$(mktemp -d); trap 'rm -rf -- "$work"' EXIT
cd "$work"
git init -q; git -c user.name=Fixture -c user.email=fixture@example.invalid commit -q --allow-empty -m fixture
head=$(git rev-parse HEAD)
wrong=0000000000000000000000000000000000000000
n=0
ok(){ "$@" >/dev/null 2>&1; n=$((n+1)); }
reject(){ if "$@" >/dev/null 2>&1; then echo 'Unexpected admission' >&2; exit 1; fi; n=$((n+1)); }
ok env GITHUB_REF=refs/heads/main GITHUB_SHA="$head" bash "$script" "$head"
reject env GITHUB_REF=refs/heads/other GITHUB_SHA="$head" bash "$script" "$head"
reject env GITHUB_REF=refs/tags/main GITHUB_SHA="$head" bash "$script" "$head"
reject env GITHUB_REF=refs/heads/main GITHUB_SHA="$wrong" bash "$script" "$head"
reject env GITHUB_REF=refs/heads/main GITHUB_SHA="$wrong" bash "$script" "$wrong"
reject env GITHUB_REF=refs/heads/main GITHUB_SHA="$head" bash "$script" main
reject env GITHUB_REF=refs/heads/main GITHUB_SHA="$head" bash "$script"
printf '%s/%s exact signing head checks PASS\n' "$n" "$n"
