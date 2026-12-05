set -euo pipefail
script="$(cd "$(dirname "$0")" && pwd)/component-changes.sh"
tmp=$(mktemp -d)
cd "$tmp"
git init -q
git config user.name Test
git config user.email test@example.com
git config commit.gpgsign false
git config tag.gpgsign false
mkdir -p android cmd frontend docs
printf initial > cmd/main.go
git add . && git commit -qm initial
git tag v1.0.0
base=$(git rev-parse HEAD)
printf change > android/file
git add . && git commit -qm android
head=$(git rev-parse HEAD)
check() {
  local expected=$1
  shift
  : > "$tmp/output"
  env GITHUB_OUTPUT="$tmp/output" "$@" bash "$script"
  diff -u <(printf '%b' "$expected") "$tmp/output"
}
check 'go=false\nandroid=true\n' GITHUB_EVENT_NAME=push GITHUB_REF=refs/heads/main BEFORE_SHA="$base" GITHUB_SHA="$head"
check 'go=false\nandroid=true\n' GITHUB_EVENT_NAME=push GITHUB_REF=refs/tags/v1.1.0 GITHUB_REF_NAME=v1.1.0 GITHUB_SHA="$head"
check 'go=true\nandroid=true\n' GITHUB_EVENT_NAME=workflow_dispatch GITHUB_REF=refs/heads/main GITHUB_SHA="$head"
check 'go=true\nandroid=true\n' GITHUB_EVENT_NAME=push GITHUB_REF=refs/heads/main BEFORE_SHA=0000000000000000000000000000000000000000 GITHUB_SHA="$head"
printf change > frontend/file
git add frontend/file && git commit -qm frontend
check 'go=true\nandroid=false\n' GITHUB_EVENT_NAME=push GITHUB_REF=refs/heads/main BEFORE_SHA="$head" GITHUB_SHA="$(git rev-parse HEAD)"

# Documentation alone does not rebuild either component.
base=$(git rev-parse HEAD)
printf change > docs/release.md
git add docs/release.md && git commit -qm docs
check 'go=false\nandroid=false\n' GITHUB_EVENT_NAME=push GITHUB_REF=refs/heads/main BEFORE_SHA="$base" GITHUB_SHA="$(git rev-parse HEAD)"
