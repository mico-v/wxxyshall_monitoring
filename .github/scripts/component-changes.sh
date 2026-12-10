#!/usr/bin/env bash
# Report whether Go server/frontend or Android client changed since a push's
# previous commit or the previous reachable v* tag.
# - Manual workflow_dispatch or an unknown baseline defaults to building both.
# - Documentation (README.md, docs/*) and workflow YAML edits alone never force
#   rebuilding untouched components on a v* tag release.
set -euo pipefail

go=false
android=false
base=""
if [[ "${GITHUB_EVENT_NAME}" == push && "${GITHUB_REF}" == refs/tags/v* ]]; then
  base=$(git describe --tags --match 'v*' --exclude "${GITHUB_REF_NAME}" --abbrev=0 "${GITHUB_SHA}" 2>/dev/null || true)
elif [[ "${GITHUB_EVENT_NAME}" == push ]]; then
  base=${BEFORE_SHA:-}
fi

if [[ -z "$base" ]] || ! git rev-parse --verify --quiet "${base}^{commit}" >/dev/null; then
  go=true
  android=true
else
  while IFS= read -r -d '' path; do
    case "$path" in
      android/*) android=true ;;
      cmd/*|internal/*|frontend/*|go.mod|go.sum|config.example.json|login.py) go=true ;;
    esac
  done < <(git diff --name-only --no-renames -z "$base" "$GITHUB_SHA" --)
fi
printf 'go=%s\nandroid=%s\n' "$go" "$android" >> "$GITHUB_OUTPUT"
printf 'Baseline: %s; Go: %s; Android: %s\n' "${base:-none (full build)}" "$go" "$android"
