#!/usr/bin/env bash
# Frame the Play captures in the v5 Play design: the HTML store template
# (docs/release/assets/store-template/frame.html + feature.html), the same
# headlines, scenes and order as fastlane/metadata/android/*/images.
#
#   frame-play.sh            render goldie-play/out/play/<locale>/ (PNG, untracked)
#   frame-play.sh --install  also write the store JPEGs into fastlane/
#
# Play order (8 max, export dropped for the trust card — capture plan §截图标题文案矩阵):
#   1 work (tilt)  2 award  3 Fuji print  4 ID print  5 style  6 color  7 layout  8 template
# 2–4 are finished posters with no app UI (v5 art in $V5_PLAY); --install
# leaves those tracked files alone and replaces 1 and 5–8 plus the feature
# graphic. es / pt-BR reuse the English set, as the v5 set did.
#
# The engine's scripts/frame-play.py composes a different (magazine, bezel)
# layout that was never shipped; it is not used here.
set -euo pipefail

ROOT="${EWM_ROOT:-$(CDPATH= cd -- "$(dirname "$0")/.." && pwd)}"
RAW="$ROOT/goldie-play/out/raw"
OUT="$ROOT/goldie-play/out/play"
TPL="$ROOT/docs/release/assets/store-template"
SAMPLES="${EWM_SAMPLES:-/Users/rosu/Downloads/简单水印物料}"
V5_PLAY="${EWM_V5_PLAY:-$SAMPLES/play-成图}"
INSTALL="${1:-}"

python3 - "$RAW" "$OUT" "$TPL" "$SAMPLES" "$V5_PLAY" "$ROOT" "$INSTALL" <<'PY'
import os, shutil, subprocess, sys, urllib.parse
from PIL import Image

raw, out, tpl, samples, v5_play, root, install = sys.argv[1:]
render = os.path.join(tpl, "render.sh")
W, H = 1080, 1920

# Flat tiles: width chosen so the 9:16 capture fills the device hole without
# cropping its top (status bar, top bar); only the bleed below the canvas
# edge (gesture bar) is lost, as on every v5 tile.
FLAT = {"scene": "flat", "dw": "84"}
SCENES = [
    # (tile, raw id, params, {locale: (title, sub)})
    (1, "work", {"scene": "tilt", "amb": os.path.join(samples, "1787384879218.jpg")}, {
        "en-US": ("Ship the work, [[keep the credit]]", "Tiled across the image. Credit remains after every repost."),
        "zh-CN": ("作品发出去，[[署名跟着走]]", "平铺覆盖全图，转载后署名仍在"),
    }),
    (5, "style", FLAT, {
        "en-US": ("Fill, stroke, [[your style]]", "Weight, italics, outline — make the mark yours"),
        "zh-CN": ("笔画级的[[样式控制]]", "填充、描边、粗体斜体——你的水印，你的风格"),
    }),
    (6, "color", FLAT, {
        "en-US": ("Any color, [[exactly yours]]", "Presets for speed, a full picker for precision"),
        "zh-CN": ("七种预设色，[[随手取色]]", "白黑亮黄一键换，取色盘精确到一个色值"),
    }),
    (7, "layout", FLAT, {
        "en-US": ("Density and angle, [[easy to adjust]]", "Spacing and angle sliders, live on your photo"),
        "zh-CN": ("密度角度，[[随手可调]]", "水平垂直间距实时预览，铺满每一个角落"),
    }),
    (8, "template", FLAT, {
        "en-US": ("Save it once, [[reuse forever]]", "Templates for signatures, IDs and internal docs"),
        "zh-CN": ("常用水印，[[存成模板]]", "签名、证件用途——一键套用，不再重打"),
    }),
]
POSTERS = {2: "awards", 3: "hero", 4: "scenario"}
FEATURE = {
    # shot1 = Fuji + Font panel (left), shot2 = Skytree + Content panel (right)
    "en-US": ("EasyWatermark", "No network. That's safer.", "en"),
    "zh-CN": ("简单水印", "不联网，很安全", "zh"),
}


def rgb_png(path):
    im = Image.open(path)
    if im.mode != "RGB":
        im.convert("RGB").save(path, "PNG")
    return Image.open(path).size


def rel(path):
    return os.path.relpath(path, tpl)


for loc in ("en-US", "zh-CN"):
    lang = "en" if loc == "en-US" else "zh"
    dest_dir = os.path.join(out, loc)
    os.makedirs(dest_dir, exist_ok=True)
    for tile, sid, params, copy in SCENES:
        src = os.path.join(raw, loc, f"{sid}.png")
        if not os.path.isfile(src):
            raise SystemExit(f"missing raw {src}")
        title, sub = copy[loc]
        q = dict(params, shot=rel(src), title=title, sub=sub, lang=lang)
        if "amb" in q:
            q["amb"] = rel(q["amb"])
        dest = os.path.join(dest_dir, f"{tile}-{sid}.png")
        subprocess.check_call([render, dest, str(W), str(H), urllib.parse.urlencode(q)], stdout=subprocess.DEVNULL)
        assert rgb_png(dest) == (W, H), dest
        print(f"  {loc} {os.path.basename(dest)}")
    for tile, name in POSTERS.items():
        src = os.path.join(v5_play, f"play-{lang}-{name}.png")
        if os.path.isfile(src):
            shutil.copyfile(src, os.path.join(dest_dir, f"{tile}-{name}.png"))
    title, sub, lang = FEATURE[loc]
    q = {
        "shot1": rel(os.path.join(raw, loc, "style.png")),
        "shot2": rel(os.path.join(raw, loc, "work.png")),
        "title": title, "sub": sub, "lang": lang,
    }
    dest = os.path.join(dest_dir, "featureGraphic.png")
    subprocess.check_call([render, dest, "1024", "500", urllib.parse.urlencode(q)],
                          env=dict(os.environ, TEMPLATE="feature.html"), stdout=subprocess.DEVNULL)
    assert rgb_png(dest) == (1024, 500), dest
    print(f"  {loc} featureGraphic.png")

print("framed", out)

if install != "--install":
    sys.exit(0)

meta = os.path.join(root, "fastlane/metadata/android")
targets = {"en-US": ["en-US", "es", "pt-BR"], "zh-CN": ["zh-CN"]}
for loc, dests in targets.items():
    for d in dests:
        shots = os.path.join(meta, d, "images/phoneScreenshots")
        os.makedirs(shots, exist_ok=True)
        for tile, sid, _, _ in SCENES:
            im = Image.open(os.path.join(out, loc, f"{tile}-{sid}.png")).convert("RGB")
            im.save(os.path.join(shots, f"{tile}.jpg"), "JPEG", quality=90, subsampling=0)
        shutil.copyfile(os.path.join(out, loc, "featureGraphic.png"),
                        os.path.join(meta, d, "images/featureGraphic.png"))
        print(f"  installed {d}: phoneScreenshots/1,5,6,7,8.jpg + featureGraphic.png")
PY
