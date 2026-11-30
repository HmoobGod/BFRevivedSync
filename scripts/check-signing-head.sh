#!/usr/bin/env bash
# Accidental wrong-head guard, not a substitute for protecting main/workflow editors.
set -euo pipefail
[[ $# == 1 && "$1" =~ ^[0-9a-f]{40}$ ]] || { echo 'Exact reviewed commit SHA required.' >&2; exit 2; }
[[ ${GITHUB_REF:-} == refs/heads/main && ${GITHUB_SHA:-} == "$1" ]] || { echo 'Signing ref/head differs from approved commit.' >&2; exit 1; }
[[ $(git rev-parse HEAD) == "$1" ]] || { echo 'Checked-out head differs from approved commit.' >&2; exit 1; }
printf 'Reviewed signing head verified: %s\n' "$1"
