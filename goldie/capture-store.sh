#!/usr/bin/env bash
# Capture App Store raws per locale: iPhone 6.9" stills (+ the live preview
# clip) and iPad 13" stills, then frame them with goldie/frame-store.sh.
#
#   goldie/out/raw/iphone-6.9/<locale>/{work,award,style,idcard,color,layout,template,export}.png
#   goldie/out/raw/iphone-6.9/<locale>/manifest.json   (goldie capture manifest for that locale)
#   goldie/out/raw/iphone-6.9/<locale>/preview-tour.mp4 (EWM_PREVIEW_LOCALES, default en-US zh-CN)
#   goldie/out/raw/ipad-13/<locale>/{work,style,idcard,layout,export}.png
#
# Each locale is a launch argument (-AppleLanguages / -AppleLocale), not a
# simulator-wide setting. Before a locale's scenes the app is stopped and its
# Documents/ get the same watermark config and localized templates as the
# Play set (goldie-play/seed-state.py), so no product change is needed.
# Launch and wait until the scene is ready BEFORE recording, so clips never
# start on SpringBoard / the home screen.
#
# Build first, from this checkout (Release, simulator: the seed hook is
# simulator-only):
#   ./gradlew :shared:linkReleaseFrameworkIosSimulatorArm64
#   EW_SKIP_KOTLIN_FRAMEWORK=1 xcodebuild -project iosApp/iosApp.xcodeproj -scheme iosApp \
#     -configuration Release -sdk iphonesimulator -destination 'generic/platform=iOS Simulator' \
#     -derivedDataPath build/ios_goldie_dd build
#
# One simulator at a time: a device this script boots is shut down before the
# next one boots (and on exit). A device that was already booted is left up.
set -euo pipefail

IPHONE_UDID="${UDID:-2593E468-6284-44B0-98CA-EFB336747E7D}"   # iPhone 17 Pro Max
IPAD_UDID="${IPAD_UDID:-8B299BA0-57AD-4854-B318-3108A088FA15}" # iPad Pro 13-inch (M5)
BUNDLE="me.rosuh.easywatermark.ios"
ROOT="${EWM_ROOT:-$(CDPATH= cd -- "$(dirname "$0")/.." && pwd)}"
APP="${EWM_IOS_APP:-$ROOT/build/ios_goldie_dd/Build/Products/Release-iphonesimulator/iosApp.app}"
# shellcheck source=resolve-engine.sh
. "$ROOT/goldie/resolve-engine.sh"
resolve_goldie_engine
OUT="$ROOT/goldie/out"
SEED_WORK="$OUT/seed-ios"
SEED_DB="$ROOT/iosApp/iosApp/Resources/Seed/ewm-db-eng.db"  # schema + Room identity only; rows are replaced
V5="/Users/rosu/Downloads/简单水印物料/v5-成图"
ARGENT="${GOLDIE_ARGENT_BIN:-/Users/rosu/n/lib/node_modules/goldie/node_modules/@swmansion/argent/dist/cli.js}"
read -r -a LOCALES <<<"${EWM_LOCALES:-en-US zh-CN zh-TW ja}"
read -r -a DEVICES <<<"${EWM_DEVICES:-iphone ipad}"
read -r -a PREVIEW_LOCALES <<<"${EWM_PREVIEW_LOCALES-en-US zh-CN}"

UDID=""
EXPECT_W=0
EXPECT_H=0
RAW=""
LANG_ARGS=()
BOOTED_HERE=""

lang_args() {
  case "$1" in
    en-US) LANG_ARGS=(-AppleLanguages "(en-US)" -AppleLocale en_US) ;;
    zh-CN) LANG_ARGS=(-AppleLanguages "(zh-Hans-CN)" -AppleLocale zh_CN) ;;
    zh-TW) LANG_ARGS=(-AppleLanguages "(zh-Hant-TW)" -AppleLocale zh_TW) ;;
    ja) LANG_ARGS=(-AppleLanguages "(ja-JP)" -AppleLocale ja_JP) ;;
    *) echo "FAIL unknown locale $1" >&2; exit 1 ;;
  esac
}

device_state() {
  xcrun simctl list devices | awk -v id="$1" 'index($0, id) { gsub(/.*\(|\).*/, "", $NF); print $NF; exit }'
}

boot_device() {
  local udid="$1"
  if [[ "$(device_state "$udid")" != "Booted" ]]; then
    echo "  boot $udid"
    xcrun simctl boot "$udid"
    BOOTED_HERE="$udid"
  fi
  xcrun simctl bootstatus "$udid" -b >/dev/null
}

shutdown_booted_here() {
  if [[ -n "$BOOTED_HERE" ]]; then
    echo "  shutdown $BOOTED_HERE"
    xcrun simctl shutdown "$BOOTED_HERE" || true
    BOOTED_HERE=""
  fi
}
trap shutdown_booted_here EXIT

pin_status_bar() {
  xcrun simctl status_bar "$UDID" override \
    --time "9:41" \
    --batteryState charged \
    --batteryLevel 100 \
    --wifiMode active \
    --wifiBars 3 \
    --cellularMode active \
    --cellularBars 4 \
    --dataNetwork 5g
}

assert_size() {
  local file="$1"
  local w h
  w=$(sips -g pixelWidth "$file" | awk '/pixelWidth/ {print $2}')
  h=$(sips -g pixelHeight "$file" | awk '/pixelHeight/ {print $2}')
  if [[ "$w" != "$EXPECT_W" || "$h" != "$EXPECT_H" ]]; then
    echo "FAIL $file is ${w}x${h}, expected ${EXPECT_W}x${EXPECT_H}" >&2
    exit 1
  fi
}

# Watermark config + localized templates into the app's Documents/ while it is stopped.
seed_state() {
  local loc="$1" docs
  xcrun simctl terminate "$UDID" "$BUNDLE" >/dev/null 2>&1 || true
  sleep 0.4
  docs="$(xcrun simctl get_app_container "$UDID" "$BUNDLE" data)/Documents"
  mkdir -p "$docs" "$SEED_WORK"
  python3 "$ROOT/goldie-play/seed-state.py" prefs "$docs/sp_water_mark_config.preferences_pb"
  cp "$SEED_DB" "$SEED_WORK/ewm-db"
  python3 "$ROOT/goldie-play/seed-state.py" templates "$SEED_WORK/ewm-db" "$loc"
  cp "$SEED_WORK/ewm-db" "$docs/ewm-db"
  # The db above is self-contained; empty journal files make SQLite start clean.
  : >"$docs/ewm-db-wal"
  : >"$docs/ewm-db-shm"
}

launch_seed() {
  local scene="$1"
  xcrun simctl terminate "$UDID" "$BUNDLE" >/dev/null 2>&1 || true
  sleep 0.4
  xcrun simctl launch "$UDID" "$BUNDLE" "${LANG_ARGS[@]}" -storeSeedScene "$scene" >/dev/null
}

# Tap an invisible store-seed-<name> hook (UIKit, in the accessibility tree).
# In the editor the hook applies the scene without re-importing, so the
# focused photo stays.
tap_hook() {
  local name="$1" xy
  xy=$(node "$ARGENT" run describe --udid "$UDID" | python3 -c '
import json, re, sys
d = json.load(sys.stdin)["description"]
m = re.search(r"id=\"store-seed-%s\"\s+\(([\d.]+), ([\d.]+), ([\d.]+), ([\d.]+)\)" % sys.argv[1], d)
if not m:
    raise SystemExit("hook store-seed-%s not on screen" % sys.argv[1])
x, y, w, h = map(float, m.groups())
print(f"{x + w / 2:.4f} {y + h / 2:.4f}")
' "$name")
  node "$ARGENT" run gesture-tap --udid "$UDID" --x "${xy% *}" --y "${xy#* }" >/dev/null
}

# scene: a -storeSeedScene value, or photo+<hook> to open the Skytree photo
# first and then apply <hook> in place (templates / export focus the first
# photo, the ID card, when they are the launch scene).
screenshot_scene() {
  local id="$1"
  local scene="$2"
  local wait_s="$3"
  echo "    $id (scene=$scene)"
  if [[ "$scene" == photo+* ]]; then
    launch_seed photo
    sleep 13
    tap_hook "${scene#photo+}"
  else
    launch_seed "$scene"
  fi
  sleep "$wait_s"
  pin_status_bar
  sleep 0.8
  pin_status_bar
  sleep 0.4
  xcrun simctl io "$UDID" screenshot "$RAW/${id}.png" >/dev/null
  assert_size "$RAW/${id}.png"
}

# Finished v5 posters (no simulator). Framing replaces the award tile with the
# full-bleed card (apply-posters.sh); the raw only satisfies the manifest.
scale_poster() {
  local src="$1"
  local dest="$2"
  python3 "$GOLDIE_HOME/scripts/pad-posters.py" "$src" "$dest" "$EXPECT_W" "$EXPECT_H"
  assert_size "$dest"
}

# Launch and settle FIRST, then record WHILE driving chrome. A hold of a
# finished scene is a still; the store preview must show the UI changing.
record_live_tour() {
  local file="$RAW/preview-tour.mp4"
  echo "    preview tour (seed photo, then live Color tool / swatch / Tile gap / Export)"
  launch_seed photo
  sleep 13
  pin_status_bar
  node "$ARGENT" run screen-recording-start --udid "$UDID" --no-trimStatic --no-showTouches --timeLimitSeconds 30
  (
    cd "$ROOT"
    node "$ARGENT" flow run store-preview-tour --device "$UDID"
  )
  local json
  json=$(node "$ARGENT" run screen-recording-stop --udid "$UDID" --json)
  python3 -c 'import json,sys,shutil; shutil.copy(json.loads(sys.argv[1])["video"], sys.argv[2])' "$json" "$file"
  if [[ ! -s "$file" ]]; then
    echo "FAIL preview clip missing: $file" >&2
    exit 1
  fi
  # Browser-playable remux (the engine script defaults to the main checkout).
  local tmp="$SEED_WORK/remux"
  mkdir -p "$tmp/goldie/out/raw/iphone-6.9"
  mv "$file" "$tmp/goldie/out/raw/iphone-6.9/preview-tour.mp4"
  GOLDIE_APP_ROOT="$tmp" "$GOLDIE_HOME/scripts/remux-preview.sh"
  mv "$tmp/goldie/out/raw/iphone-6.9/preview-tour.mp4" "$file"
  trim_tail "$file"
}

# The recorder's last frames show the real status bar (the override drops as
# the recording stops): cut the final half second.
trim_tail() {
  local file="$1" dur
  dur=$(ffprobe -v error -show_entries format=duration -of default=nw=1:nk=1 "$file")
  ffmpeg -y -loglevel error -i "$file" -t "$(python3 -c "print(f'{float(\"$dur\") - 0.5:.3f}')")" \
    -c copy -movflags +faststart "$file.trim.mp4"
  mv "$file.trim.mp4" "$file"
}

# goldie reads one capture manifest per device; frame-store.sh copies the
# locale's manifest into place before `goldie frame --locale`.
write_manifest() {
  python3 - "$RAW" "$UDID" <<'PY'
import datetime, json, os, subprocess, sys
raw, udid = sys.argv[1:]
ids = ["work", "award", "style", "idcard", "color", "layout", "template", "export"]
manifest = {
    "device": "iphone-6.9",
    "udid": udid,
    "capturedAt": datetime.datetime.now(datetime.timezone.utc).isoformat().replace("+00:00", "Z"),
    "screenshots": [{"sceneId": i, "file": os.path.join(raw, f"{i}.png")} for i in ids],
}
tour = os.path.join(raw, "preview-tour.mp4")
if os.path.isfile(tour):
    dur = float(subprocess.check_output([
        "ffprobe", "-v", "error", "-show_entries", "format=duration",
        "-of", "default=nw=1:nk=1", tour], text=True).strip())
    print(f"    preview {dur:.1f}s")
    if dur < 15 or dur > 30:
        raise SystemExit(f"preview {dur:.1f}s is outside 15-30s")
    manifest["preview"] = {"sceneId": "preview", "clips": [
        {"segmentId": "tour", "file": tour, "durationSeconds": dur}]}
with open(os.path.join(raw, "manifest.json"), "w") as f:
    json.dump(manifest, f, indent=2)
    f.write("\n")
PY
}

prepare_device() {
  boot_device "$UDID"
  xcrun simctl ui "$UDID" appearance dark
  xcrun simctl install "$UDID" "$APP"
  pin_status_bar
}

capture_iphone() {
  UDID="$IPHONE_UDID"
  EXPECT_W=1320
  EXPECT_H=2868
  echo "> iPhone 17 Pro Max ($UDID)"
  prepare_device
  local loc poster
  for loc in "${LOCALES[@]}"; do
    RAW="$OUT/raw/iphone-6.9/$loc"
    mkdir -p "$RAW"
    lang_args "$loc"
    echo "  $loc"
    seed_state "$loc"
    screenshot_scene work photo 13
    screenshot_scene style style 13
    screenshot_scene idcard idcard 13
    screenshot_scene color color 13
    screenshot_scene layout layout 13
    screenshot_scene template photo+templates 3
    screenshot_scene export photo+export 3
    case "$loc" in zh-*) poster=zh ;; *) poster=en ;; esac
    scale_poster "$V5/v5-${poster}-awards.png" "$RAW/award.png"
    if [[ " ${PREVIEW_LOCALES[*]:-} " == *" $loc "* ]]; then
      record_live_tour
    fi
    write_manifest
  done
  xcrun simctl terminate "$UDID" "$BUNDLE" >/dev/null 2>&1 || true
  xcrun simctl status_bar "$UDID" clear || true
  shutdown_booted_here
}

capture_ipad() {
  UDID="$IPAD_UDID"
  EXPECT_W=2064
  EXPECT_H=2752
  echo "> iPad Pro 13-inch (M5) ($UDID)"
  prepare_device
  local loc
  for loc in "${LOCALES[@]}"; do
    RAW="$OUT/raw/ipad-13/$loc"
    mkdir -p "$RAW"
    lang_args "$loc"
    echo "  $loc"
    seed_state "$loc"
    screenshot_scene work photo 13
    screenshot_scene style style 13
    screenshot_scene idcard idcard 13
    screenshot_scene layout layout 13
    screenshot_scene export photo+export 3
  done
  xcrun simctl terminate "$UDID" "$BUNDLE" >/dev/null 2>&1 || true
  xcrun simctl status_bar "$UDID" clear || true
  shutdown_booted_here
}

if [[ ! -d "$APP" ]]; then
  echo "FAIL $APP missing: build the Release simulator app first (see header)" >&2
  exit 1
fi
for dev in "${DEVICES[@]}"; do
  case "$dev" in
    iphone) capture_iphone ;;
    ipad) capture_ipad ;;
    *) echo "FAIL unknown device $dev (iphone | ipad)" >&2; exit 1 ;;
  esac
done
echo "capture-store done; frame with goldie/frame-store.sh"
