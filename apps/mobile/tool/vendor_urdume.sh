#!/usr/bin/env bash
# Refreshes the vendored Urdume kit (packages/urdume) from a local clone at a given ref.
# The kit repository is private, so CI cannot fetch it as a git dependency; the copy is
# committed instead. Usage: tool/vendor_urdume.sh <ref>   (URDUME_DIR defaults to ../../../urdume)
set -euo pipefail
ref="${1:?usage: tool/vendor_urdume.sh <ref>}"
here="$(cd "$(dirname "$0")/.." && pwd)"
src="${URDUME_DIR:-$here/../../../urdume}"
commit="$(git -C "$src" rev-parse --verify "$ref^{commit}")"
dest="$here/packages/urdume"
rm -rf "$dest"
mkdir -p "$dest"
git -C "$src" archive "$commit" lib pubspec.yaml LICENSE | tar -x -C "$dest"
cat > "$dest/UPSTREAM.md" <<MD
# Vendored Urdume

Copy of \`heitorschleder/urdume\` at commit \`$commit\` (lib/, pubspec.yaml, LICENSE).
Do not edit these files here; change the kit in its own repository and run
\`tool/vendor_urdume.sh <ref>\` from \`apps/mobile\` to refresh the copy.
MD
echo "Vendored urdume $commit"
