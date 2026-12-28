#!/usr/bin/env bash
# Publish one component's release artifacts and the latest manifest to wxxyshall.mioc.cc.
set -euo pipefail

if [[ $# -lt 6 ]]; then
  echo "Usage: $0 <android|server> <tag> <version-name> <version-code|-> <artifact-dir> <file>..." >&2
  exit 2
fi

component=$1
tag=$2
version_name=$3
version_code=$4
artifact_dir=$5
shift 5

endpoint=${WXXYSYSHALL_RELEASE_ENDPOINT:-https://wxxyshall.mioc.cc}
endpoint=${endpoint%/}
token=${CLOUDFLARE_RELEASE_ADMIN_TOKEN:-}

if [[ -z "$token" ]]; then
  echo "CLOUDFLARE_RELEASE_ADMIN_TOKEN is required" >&2
  exit 1
fi
if [[ "$component" != "android" && "$component" != "server" ]]; then
  echo "Unsupported component: $component" >&2
  exit 1
fi
if [[ ! "$tag" =~ ^v[0-9]+(\.[0-9]+){1,3}([-+][0-9A-Za-z.-]+)?$ ]]; then
  echo "Invalid release tag: $tag" >&2
  exit 1
fi
if [[ ! "$version_name" =~ ^[0-9]+(\.[0-9]+){1,3}(\+[0-9A-Za-z.-]+)?$ ]]; then
  echo "Invalid version name: $version_name" >&2
  exit 1
fi
if [[ "$component" == "android" ]]; then
  if [[ ! "$version_code" =~ ^[0-9]+$ || "$version_code" == "0" ]]; then
    echo "Android releases require a positive version code" >&2
    exit 1
  fi
  manifest_version_code=$version_code
else
  manifest_version_code=""
fi
if [[ ! -d "$artifact_dir" ]]; then
  echo "Artifact directory does not exist: $artifact_dir" >&2
  exit 1
fi
if [[ $# -eq 0 ]]; then
  echo "At least one release artifact is required" >&2
  exit 1
fi

for command in curl jq sha256sum; do
  command -v "$command" >/dev/null || {
    echo "Required command not found: $command" >&2
    exit 1
  }
done

temp_dir=$(mktemp -d)
trap 'rm -rf "$temp_dir"' EXIT
artifact_records="$temp_dir/artifacts.jsonl"
: >"$artifact_records"

for artifact in "$@"; do
  if [[ ! -f "$artifact" ]]; then
    echo "Release artifact does not exist: $artifact" >&2
    exit 1
  fi
  name=$(basename "$artifact")
  if [[ ! "$name" =~ ^[A-Za-z0-9][A-Za-z0-9._-]{0,127}$ || "$name" == *..* ]]; then
    echo "Unsafe release artifact name: $name" >&2
    exit 1
  fi
  case "$name" in
    *.apk) content_type="application/vnd.android.package-archive" ;;
    *.gz) content_type="application/gzip" ;;
    *.zip) content_type="application/zip" ;;
    *)
      echo "Unsupported release artifact type: $name" >&2
      exit 1
      ;;
  esac
  sha256=$(sha256sum "$artifact" | awk '{print $1}')
  size=$(wc -c <"$artifact" | tr -d '[:space:]')
  if [[ ! "$size" =~ ^[0-9]+$ || "$size" -le 0 || "$size" -gt $((95 * 1024 * 1024)) ]]; then
    echo "Release artifact size is invalid or exceeds 95 MiB: $name" >&2
    exit 1
  fi

  response_file="$temp_dir/artifact-response.json"
  headers_file="$temp_dir/artifact-response.headers"
  status_file="$temp_dir/artifact-response.status"
  if ! curl --http1.1 --fail-with-body --silent --show-error \
    --connect-timeout 15 --max-time 600 \
    --retry 3 --retry-delay 2 --retry-connrefused --retry-all-errors \
    --request PUT \
    --header "Authorization: Bearer $token" \
    --header "Content-Type: $content_type" \
    --header "Expect:" \
    --header "X-Wxxyshall-SHA256: $sha256" \
    --output "$response_file" \
    --dump-header "$headers_file" \
    --write-out '%{http_code}' \
    --upload-file "$artifact" \
    "$endpoint/v1/admin/releases/$component/$tag/$name" >"$status_file"; then
    printf 'Release artifact upload failed for %s (HTTP %s)\n' \
      "$name" "$(cat "$status_file")" >&2
    cat "$headers_file" >&2
    cat "$response_file" >&2
    exit 1
  fi

  jq -nc \
    --arg name "$name" \
    --arg sha256 "$sha256" \
    --arg content_type "$content_type" \
    --argjson size "$size" \
    '{name: $name, sha256: $sha256, size: $size, contentType: $content_type}' \
    >>"$artifact_records"
done

jq -s '.' "$artifact_records" >"$temp_dir/artifacts.json"
published_at=$(date -u +%Y-%m-%dT%H:%M:%SZ)
notes=${WXXYSYSHALL_RELEASE_NOTES:-}
if [[ -z "$notes" ]] && command -v git >/dev/null 2>&1; then
  notes=$(git log -1 --pretty=%s 2>/dev/null || true)
fi

jq -n \
  --arg component "$component" \
  --arg tag "$tag" \
  --arg version_name "$version_name" \
  --arg version_code "$manifest_version_code" \
  --arg published_at "$published_at" \
  --arg notes "$notes" \
  --slurpfile artifacts "$temp_dir/artifacts.json" \
  '
    {
      schemaVersion: 1,
      component: $component,
      tagName: $tag,
      versionName: $version_name,
      publishedAt: $published_at,
      notes: $notes,
      artifacts: $artifacts[0]
    }
    + (if $version_code == "" then {} else {versionCode: ($version_code | tonumber)} end)
  ' >"$temp_dir/manifest.json"

response_file="$temp_dir/manifest-response.json"
headers_file="$temp_dir/manifest-response.headers"
status_file="$temp_dir/manifest-response.status"
if ! curl --http1.1 --fail-with-body --silent --show-error \
  --connect-timeout 15 --max-time 60 \
  --retry 3 --retry-delay 2 --retry-connrefused --retry-all-errors \
  --request PUT \
  --header "Authorization: Bearer $token" \
  --header "Content-Type: application/json" \
  --header "Expect:" \
  --output "$response_file" \
  --dump-header "$headers_file" \
  --write-out '%{http_code}' \
  --upload-file "$temp_dir/manifest.json" \
  "$endpoint/v1/admin/releases/$component" >"$status_file"; then
  printf 'Release manifest publish failed for %s (HTTP %s)\n' \
    "$component" "$(cat "$status_file")" >&2
  cat "$headers_file" >&2
  cat "$response_file" >&2
  exit 1
fi

echo "Published $component $tag to $endpoint"
