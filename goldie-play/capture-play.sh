#!/usr/bin/env bash
# Capture Play Store stills on a 1080×1920 Android emulator, then frame them
# with the v5 Play design (frame-play.sh). Does not touch the iOS simulator.
#
# ROOT is the checkout this script lives in (a worktree captures its own
# build); EWM_ROOT overrides. Build the APK first, from that checkout:
#   ./gradlew :app:assembleDebug
# The debug build is required: the storeSeedScene hook is BuildConfig.DEBUG
# only, and run-as seeds the watermark config / templates. Its only visible
# difference is the launcher label, which no capture shows.
set -euo pipefail

ROOT="${EWM_ROOT:-$(CDPATH= cd -- "$(dirname "$0")/.." && pwd)}"
# shellcheck source=../goldie/resolve-engine.sh
. "$ROOT/goldie/resolve-engine.sh"
resolve_goldie_engine
RAW="$ROOT/goldie-play/out/raw"
SAMPLES="${EWM_SAMPLES:-/Users/rosu/Downloads/简单水印物料}"
PKG="${PLAY_PKG:-me.rosuh.easywatermark.debug}"
ACTIVITY="me.rosuh.easywatermark.ui.MainActivity"
# Native 1080 px wide at 420 dpi: pinning 1080×1920 only shortens the screen.
AVD="${PLAY_AVD:-EWM_API35}"
EXPECT_W=1080
EXPECT_H=1920
STORE_DIR=/sdcard/Pictures/EwmStore
WORK="$ROOT/goldie-play/out/seed"  # pulled db / prefs, untracked like the rest of out/

adb_bin() {
  if command -v adb >/dev/null 2>&1; then
    command -v adb
    return
  fi
  for d in "${ANDROID_HOME:-}" "$HOME/Library/Android/sdk"; do
    if [[ -n "${d:-}" && -x "$d/platform-tools/adb" ]]; then
      echo "$d/platform-tools/adb"
      return
    fi
  done
  echo "adb not found" >&2
  exit 1
}

ADB="$(adb_bin)"

wait_for_device() {
  local serial="$1"
  "$ADB" -s "$serial" wait-for-device
  for _ in $(seq 1 60); do
    if "$ADB" -s "$serial" shell getprop sys.boot_completed 2>/dev/null | grep -q 1; then
      return 0
    fi
    sleep 2
  done
  echo "FAIL emulator did not finish booting" >&2
  exit 1
}

ensure_emulator() {
  local serial
  serial="${ANDROID_SERIAL:-$("$ADB" devices | awk '/emulator-/{print $1; exit}')}"
  if [[ -n "${serial:-}" ]]; then
    echo "$serial"
    return
  fi
  echo "  starting $AVD headless (iPhone simulator stays up)" >&2
  local emu
  emu="${ANDROID_HOME:-$HOME/Library/Android/sdk}/emulator/emulator"
  "$emu" -avd "$AVD" -no-snapshot-load -no-snapshot-save \
    -gpu swiftshader_indirect -no-window -no-audio -memory 4096 \
    -netdelay none -netspeed full >"${TMPDIR:-/tmp}/goldie-play-emu.log" 2>&1 &
  for _ in $(seq 1 90); do
    serial="$("$ADB" devices | awk '/emulator-/{print $1; exit}')"
    if [[ -n "${serial:-}" ]]; then
      wait_for_device "$serial"
      echo "$serial"
      return
    fi
    sleep 2
  done
  echo "FAIL could not start $AVD" >&2
  exit 1
}

sh_adb() { "$ADB" -s "$SERIAL" shell "$@"; }

pin_size() {
  sh_adb wm size "${EXPECT_W}x${EXPECT_H}"
  sh_adb wm density 420
}

restore_device() {
  sh_adb am broadcast -a com.android.systemui.demo -e command exit >/dev/null 2>&1 || true
  sh_adb wm size reset >/dev/null 2>&1 || true
  sh_adb wm density reset >/dev/null 2>&1 || true
}

demo_bar() {
  local b=(am broadcast -a com.android.systemui.demo -e command)
  sh_adb settings put global sysui_demo_allowed 1 >/dev/null
  sh_adb "${b[@]}" enter >/dev/null
  sh_adb "${b[@]}" clock -e hhmm 0941 >/dev/null
  sh_adb "${b[@]}" battery -e level 100 -e plugged false >/dev/null
  sh_adb "${b[@]}" network -e wifi show -e level 4 -e fully true >/dev/null
  # API 35 SystemUI ignores the demo datatype and keeps the emulator's real
  # "3G" glyph, so the mobile slot is hidden: 9:41, Wi-Fi, full battery.
  sh_adb "${b[@]}" network -e mobile hide >/dev/null
  sh_adb "${b[@]}" notifications -e visible false >/dev/null
}

scan() { sh_adb am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d "file://$STORE_DIR/$1" >/dev/null || true; }

# The seed hook opens every ewm_store_* image (name order) and focuses index 1
# (index 0 for idcard). stage_samples <second> decides which photo is index 1:
#   photo → Skytree (work / export), fuji → Fuji car park (style, color, layout, templates)
stage_samples() {
  local second="$1" f
  sh_adb mkdir -p "$STORE_DIR"
  # Park every earlier seed file (earlier runs used other names) outside the prefix.
  for f in $(sh_adb ls "$STORE_DIR" | tr -d '\r' | grep '^ewm_store_' || true); do
    sh_adb mv "$STORE_DIR/$f" "$STORE_DIR/parked_$f"
    scan "$f"
    scan "parked_$f"
  done
  "$ADB" -s "$SERIAL" push "$SAMPLES/sample-id-card.png" "$STORE_DIR/ewm_store_0_id.png" >/dev/null
  if [[ "$second" == fuji ]]; then
    "$ADB" -s "$SERIAL" push "$SAMPLES/1000019783.jpeg" "$STORE_DIR/ewm_store_1_fuji.jpeg" >/dev/null
    "$ADB" -s "$SERIAL" push "$SAMPLES/1787384879218.jpg" "$STORE_DIR/ewm_store_2_photo.jpg" >/dev/null
  else
    "$ADB" -s "$SERIAL" push "$SAMPLES/1787384879218.jpg" "$STORE_DIR/ewm_store_1_photo.jpg" >/dev/null
    "$ADB" -s "$SERIAL" push "$SAMPLES/1000019783.jpeg" "$STORE_DIR/ewm_store_2_fuji.jpeg" >/dev/null
  fi
  for f in $(sh_adb ls "$STORE_DIR" | tr -d '\r' | grep '^ewm_store_'); do scan "$f"; done
  sleep 2
  local names
  names="$(sh_adb content query --uri content://media/external/images/media \
    --projection _display_name --where "_display_name\ LIKE\ \'ewm_store_%\'" | tr -d '\r' |
    sed -n 's/.*_display_name=//p' | sort | tr '\n' ' ')"
  echo "  samples: $names"
  case "$names" in
    "ewm_store_0_id.png ewm_store_1_${second}"*) ;;
    *) echo "FAIL MediaStore order is not id, $second, … ($names)" >&2; exit 1 ;;
  esac
}

grant_perms() {
  sh_adb pm grant "$PKG" android.permission.READ_MEDIA_IMAGES >/dev/null 2>&1 || true
  sh_adb pm grant "$PKG" android.permission.READ_EXTERNAL_STORAGE >/dev/null 2>&1 || true
  sh_adb appops set "$PKG" READ_MEDIA_IMAGES allow >/dev/null 2>&1 || true
}

set_locale() {
  local loc="$1"
  sh_adb cmd locale set-app-locales "$PKG" --locales "$loc" >/dev/null || \
    sh_adb cmd locale set-app-locales "$PKG" "$loc" >/dev/null || true
}

run_as_put() {
  local src="$1" dest="$2"
  "$ADB" -s "$SERIAL" push "$src" /data/local/tmp/ewm-seed.bin >/dev/null
  sh_adb run-as "$PKG" sh -c "'cp /data/local/tmp/ewm-seed.bin $dest'"
}

# Watermark config + localized templates, written while the app is stopped.
seed_state() {
  local loc="$1" f
  sh_adb am force-stop "$PKG"
  # First launch creates the Room db and the datastore folder.
  if ! sh_adb run-as "$PKG" ls databases/ewm-db >/dev/null 2>&1; then
    sh_adb am start -n "$PKG/$ACTIVITY" >/dev/null
    sleep 5
    sh_adb am force-stop "$PKG"
  fi
  python3 "$ROOT/goldie-play/seed-state.py" prefs "$WORK/prefs.pb"
  sh_adb run-as "$PKG" mkdir -p files/datastore
  run_as_put "$WORK/prefs.pb" files/datastore/sp_water_mark_config.preferences_pb
  for f in ewm-db ewm-db-wal ewm-db-shm; do
    "$ADB" -s "$SERIAL" exec-out run-as "$PKG" cat "databases/$f" >"$WORK/$f" 2>/dev/null || : >"$WORK/$f"
  done
  python3 "$ROOT/goldie-play/seed-state.py" templates "$WORK/ewm-db" "$loc"
  run_as_put "$WORK/ewm-db" databases/ewm-db
  # The WAL was folded into ewm-db above; empty files make SQLite start clean.
  sh_adb run-as "$PKG" sh -c "': > databases/ewm-db-wal; : > databases/ewm-db-shm'"
}

launch_seed() {
  local scene="$1"
  sh_adb am force-stop "$PKG" >/dev/null
  sleep 0.4
  sh_adb am start -n "$PKG/$ACTIVITY" --es storeSeedScene "$scene" >/dev/null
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

screenshot_scene() {
  local locale="$1"
  local id="$2"
  local scene="$3"
  local wait_s="$4"
  local dest="$RAW/$locale/${id}.png"
  echo "  $locale $id (seed=$scene)"
  mkdir -p "$(dirname "$dest")"
  launch_seed "$scene"
  sleep "$wait_s"
  demo_bar
  sleep 0.8
  "$ADB" -s "$SERIAL" exec-out screencap -p > "$dest"
  assert_size "$dest"
}

SERIAL="$(ensure_emulator)"
echo "> Play capture $SERIAL (from $ROOT)"
trap restore_device EXIT
mkdir -p "$WORK"
pin_size
sh_adb cmd uimode night yes >/dev/null || true

APK="$ROOT/app/build/outputs/apk/debug/app-debug.apk"
if [[ ! -f "$APK" ]]; then
  echo "FAIL $APK missing — build :app:assembleDebug first" >&2
  exit 1
fi
"$ADB" -s "$SERIAL" install -r "$APK" >/dev/null
grant_perms

for loc in en-US zh-CN; do
  set_locale "$loc"
  seed_state "$loc"
  stage_samples photo
  screenshot_scene "$loc" work photo 13
  screenshot_scene "$loc" idcard idcard 13
  screenshot_scene "$loc" export export 12
  stage_samples fuji
  screenshot_scene "$loc" style style 13
  screenshot_scene "$loc" color color 13
  screenshot_scene "$loc" layout layout 13
  screenshot_scene "$loc" template templates 12
done

"$ROOT/goldie-play/frame-play.sh"
echo "capture-play done"
