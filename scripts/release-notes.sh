#!/usr/bin/env bash
# Prints the CHANGELOG.md section of a version as GitHub Release notes. Relative links point to the version's tag.
set -euo pipefail

if [[ $# -ne 1 || -z "$1" ]]; then
  echo "Usage: $0 <version>" >&2
  exit 2
fi

version=$1
repo_root=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd)
base_url="https://github.com/hoangluongtran0309/vietnam-integrations/blob/v$version"

notes=$(awk -v heading="## [$version]" '
  /^## / { inside = index($0, heading) == 1; next }
  inside' "$repo_root/CHANGELOG.md" \
  | BASE_URL="$base_url" perl -pe 's{\]\((?!https?://|mailto:|#)([^)]+)\)}{]($ENV{BASE_URL}/$1)}g')

if [[ -z "${notes//[[:space:]]/}" ]]; then
  echo "CHANGELOG.md has no notes for version $version" >&2
  exit 1
fi

printf '%s\n' "$notes" | sed '/./,$!d'
