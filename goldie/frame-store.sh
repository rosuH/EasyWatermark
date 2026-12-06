#!/usr/bin/env bash
# Frame the per-locale App Store raws from capture-store.sh.
#   iPhone 6.9": goldie engine layout (goldie.config.ts + goldie.design.json), one
#                locale at a time, then the v5 award card. The CLI is the rosuH/goldie
#                engine checkout run with bun: the global npm goldie 0.2.1 has no
#                "poster" layout, which the award scene needs.
#   iPad 13":    frame-ipad-store.sh (store-template, device=tablet).
# Output: goldie/out/screenshots/{6.9,13}/<locale>/, goldie/out/previews/6.9/<locale>/
set -euo pipefail

ROOT="${EWM_ROOT:-$(CDPATH= cd -- "$(dirname "$0")/.." && pwd)}"
# shellcheck source=resolve-engine.sh
. "$ROOT/goldie/resolve-engine.sh"
resolve_goldie_engine
goldie_cli() {
  if [[ -n "${GOLDIE_CLI:-}" ]]; then
    node "$GOLDIE_CLI" "$@"
  else
    bun --no-install "$GOLDIE_HOME/src/cli.ts" "$@"
  fi
}
read -r -a LOCALES <<<"${EWM_LOCALES:-en-US zh-CN zh-TW ja}"
RAW="$ROOT/goldie/out/raw/iphone-6.9"

cd "$ROOT/goldie"
for loc in "${LOCALES[@]}"; do
  if [[ ! -f "$RAW/$loc/manifest.json" ]]; then
    echo "FAIL $RAW/$loc/manifest.json missing: run capture-store.sh" >&2
    exit 1
  fi
  echo "> 6.9 $loc"
  # goldie reads raw/<device>/manifest.json; each locale has its own raws.
  cp "$RAW/$loc/manifest.json" "$RAW/manifest.json"
  goldie_cli frame --config goldie.config.ts --device iphone-6.9 --locale "$loc"
  if python3 -c 'import json,sys; sys.exit(0 if json.load(open(sys.argv[1])).get("preview") else 1)' "$RAW/manifest.json"; then
    goldie_cli preview --config goldie.config.ts --device iphone-6.9 --locale "$loc"
  fi
done

EWM_ROOT="$ROOT" "$ROOT/goldie/apply-posters.sh"
EWM_ROOT="$ROOT" "$ROOT/goldie/frame-ipad-store.sh"
echo "frame-store done"
