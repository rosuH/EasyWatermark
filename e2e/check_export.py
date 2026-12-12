#!/usr/bin/env python3
"""Host-side oracle: the journey exported a real, watermarked, metadata-free image.

usage: check_export.py android|ios <serial|udid> <unix-start-time>
       check_export.py --stats <image> [<image> ...]   (calibration: print the numbers per image)

Candidates are images created at/after <start> (host clock; emulator and simulator share it):
  android: MediaStore rows in Pictures/EasyWaterMark/ (date_added), pulled with adb.
  ios:     files in the simulator's Photos library DCIM folder (mtime), minus byte copies of the
           fixture (prepare_media.py / addMedia put those there too).
Every candidate must pass, and there must be at least one:
  1. not a byte copy of the fixture, fully decodes (macOS `sips`), same size as the fixture;
  2. watermark pixels: compared with the decoded fixture inside the 12 flat colour blocks
     (block edges excluded, so JPEG ringing does not count), the share of changed pixels lies in
     [MIN_SHARE, MAX_SHARE], at least MIN_BLOCKS blocks carry watermark (Repeat tiles it), and
     the changed pixels are darker than the fixture (the journey sets the colour to Black);
  3. no EXIF / GPS: the fixture carries Make, DateTimeOriginal and GPS; the app strips EXIF
     (ADR-0009), so none of those tags (nor the fixture's values, nor XMP GPS) may survive.
Prints one line per candidate and one verdict line with the reason; exit 0 pass, 1 fail.
"""
import glob, hashlib, os, re, struct, subprocess, sys, tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
sys.dont_write_bytecode = True  # no __pycache__ in e2e/
sys.path.insert(0, os.path.join(HERE, "fixtures"))
from make_fixture import BLOCK, BLOCKS, SIZE  # noqa: E402

FIXTURE = os.path.join(HERE, "fixtures", "ewm-e2e-fixture.jpg")
MARGIN = 12      # px excluded on each side of every block edge (JPEG 8x8/16x16 ringing)
PIXEL_DELTA = 40  # a pixel is "changed" when some channel differs from the fixture by more than this
# Calibration (2026-12-11, 3.2.1, fixture 1200x900 JPEG q95, 12 block interiors of 276x276 px):
#   no watermark: sips re-encode of the fixture at q80 / q50 / q20 -> 0.000% changed (flat blocks
#     survive JPEG within PIXEL_DELTA); app export with the watermark drawn at alpha 0 (regression
#     probe) -> 0.00% changed, 0/12 blocks (2 of 2 attempts).
#   real exports, default text + Black + Repeat, export JPEG q80 (4 runs each, identical numbers):
#     Android API 35: 5.35% changed, 12/12 blocks (each 4.66-5.89%), changed px luma -57
#     iOS 27.0 sim:   3.69% changed, 12/12 blocks, changed px luma -45
#   whole image replaced would be ~100%. MIN_SHARE sits ~3.7x under the lowest real export and far
#   above re-encode noise; MAX_SHARE leaves room for longer text / bigger size before it trips.
MIN_SHARE = 0.01
MAX_SHARE = 0.60
MIN_BLOCKS = 8
# The iOS Photos copy of an export carries a minimal Exif block (version, colour space, size) that
# PhotoKit writes; that is not source metadata. What must not survive is the fixture's own EXIF.
SOURCE_TAGS = {0x010F: "Make", 0x0110: "Model", 0x8825: "GPS IFD", 0x9003: "DateTimeOriginal",
               0x9011: "OffsetTimeOriginal"}
MARKERS = [(b"EWM-E2E", "fixture Make value"), (b"2099:01:01", "fixture capture date"), (b"GPSLatitude", "XMP GPS")]


def decode(path):
    """Fully decode via `sips` to BMP; return (w, h, rgb bytes top-down) or None."""
    with tempfile.TemporaryDirectory() as d:
        out = os.path.join(d, "out.bmp")
        r = subprocess.run(["sips", "-s", "format", "bmp", path, "--out", out], capture_output=True, text=True)
        if r.returncode != 0 or not os.path.exists(out):
            return None
        data = open(out, "rb").read()
    if data[:2] != b"BM":
        return None
    off = struct.unpack_from("<I", data, 10)[0]
    w, h, _, bpp, comp = struct.unpack_from("<iiHHI", data, 18)
    if bpp not in (24, 32) or comp not in (0, 3):
        return None
    step, top_down, h = bpp // 8, h < 0, abs(h)
    stride = (w * step + 3) & ~3
    rows = []
    for y in range(h):
        src = y if top_down else h - 1 - y
        row = data[off + src * stride: off + src * stride + w * step]
        b, g, r = row[0::step], row[1::step], row[2::step]
        rgb = bytearray(w * 3)
        rgb[0::3], rgb[1::3], rgb[2::3] = r, g, b
        rows.append(bytes(rgb))
    return w, h, b"".join(rows)


def compare(img, ref):
    """Changed-pixel share inside block interiors, per-block shares, mean luma delta of changed px."""
    w, _, a = img
    _, _, b = ref
    cols, rows = SIZE[0] // BLOCK, SIZE[1] // BLOCK
    total = changed = 0
    luma = 0.0
    per_block = []
    for by in range(rows):
        for bx in range(cols):
            n = c = 0
            for y in range(by * BLOCK + MARGIN, (by + 1) * BLOCK - MARGIN):
                s = (y * w + bx * BLOCK + MARGIN) * 3
                e = (y * w + (bx + 1) * BLOCK - MARGIN) * 3
                ra, rb = a[s:e], b[s:e]
                if ra == rb:
                    n += (e - s) // 3; continue
                for i in range(0, e - s, 3):
                    n += 1
                    dr, dg, db = ra[i] - rb[i], ra[i + 1] - rb[i + 1], ra[i + 2] - rb[i + 2]
                    if max(abs(dr), abs(dg), abs(db)) > PIXEL_DELTA:
                        c += 1
                        luma += 0.299 * dr + 0.587 * dg + 0.114 * db
            total += n; changed += c
            per_block.append(c / n)
    return changed / total, per_block, (luma / changed if changed else 0.0)


def exif_tags(data):
    """Tag ids of IFD0 + Exif IFD in a JPEG's APP1 Exif block (empty set when there is none)."""
    pos, tags = 2, set()
    while data[:2] == b"\xff\xd8" and pos + 4 <= len(data) and data[pos] == 0xFF and data[pos + 1] != 0xDA:
        n = struct.unpack(">H", data[pos + 2:pos + 4])[0]
        seg = data[pos + 4:pos + 2 + n]
        if data[pos + 1] == 0xE1 and seg[:6] == b"Exif\0\0":
            t = seg[6:]
            e = "<" if t[:2] == b"II" else ">"
            todo = [struct.unpack(e + "I", t[4:8])[0]]
            while todo:
                off = todo.pop()
                if off + 2 > len(t):
                    continue
                for i in range(struct.unpack(e + "H", t[off:off + 2])[0]):
                    tag, _, _, val = struct.unpack(e + "HHII", t[off + 2 + 12 * i:off + 14 + 12 * i])
                    tags.add(tag)
                    if tag == 0x8769:
                        todo.append(val)
        pos += 2 + n
    return tags


def leaks(path):
    """Fixture metadata that survived: source EXIF tags or the fixture's own values anywhere in the file."""
    data = open(path, "rb").read()
    found = [name for tag, name in SOURCE_TAGS.items() if tag in exif_tags(data)]
    return found + [name for marker, name in MARKERS if marker in data]


def sha(path):
    with open(path, "rb") as f:
        return hashlib.sha256(f.read()).hexdigest()


def android(serial, start, tmp):
    q = subprocess.run(["adb", "-s", serial, "shell",
                        "content query --uri content://media/external/images/media "
                        "--projection _display_name:relative_path:date_added"], capture_output=True, text=True).stdout
    files = []
    for line in q.splitlines():
        m = re.search(r"_display_name=(.*?), relative_path=(.*?), date_added=(\d+)", line)
        if m and m.group(2) == "Pictures/EasyWaterMark/" and int(m.group(3)) >= start:
            local = os.path.join(tmp, m.group(1))
            with open(local, "wb") as f:
                subprocess.run(["adb", "-s", serial, "exec-out", "cat", "/sdcard/" + m.group(2) + m.group(1)],
                               stdout=f, check=False)
            files.append(local)
    return files


def ios(udid, start, _tmp):
    dcim = os.path.expanduser(f"~/Library/Developer/CoreSimulator/Devices/{udid}/data/Media/DCIM")
    return [p for p in glob.glob(os.path.join(dcim, "*", "*")) if os.path.isfile(p) and os.path.getmtime(p) >= start]


def judge(path, ref):
    """Return (ok, one-line description)."""
    name = os.path.basename(path)
    img = decode(path)
    if img is None:
        return False, f"{name}: does not decode"
    if img[:2] != SIZE:
        return False, f"{name}: size {img[0]}x{img[1]}, fixture is {SIZE[0]}x{SIZE[1]}"
    share, blocks, dluma = compare(img, ref)
    marked = sum(s >= MIN_SHARE / 4 for s in blocks)
    found = leaks(path)
    desc = f"{name}: changed {share:.2%} of block interiors, {marked}/{len(blocks)} blocks marked, " \
           f"changed px luma {dluma:+.0f}, metadata {found or 'clean'}"
    if share < MIN_SHARE:
        return False, desc + f" -> no watermark (changed share below {MIN_SHARE:.0%})"
    if share > MAX_SHARE:
        return False, desc + f" -> image replaced, not watermarked (changed share above {MAX_SHARE:.0%})"
    if marked < MIN_BLOCKS:
        return False, desc + f" -> watermark not tiled (fewer than {MIN_BLOCKS} blocks marked)"
    if dluma >= 0:
        return False, desc + " -> changed pixels are not darker: the Black colour did not reach the export"
    if found:
        return False, desc + f" -> metadata survived export: {', '.join(found)}"
    return True, desc


def main():
    ref = decode(FIXTURE)
    if sys.argv[1] == "--stats":
        for p in sys.argv[2:]:
            img = decode(p)
            share, blocks, dluma = compare(img, ref)
            print(f"{os.path.basename(p)}: changed {share:.4%}, blocks min {min(blocks):.2%} max {max(blocks):.2%}, "
                  f"luma {dluma:+.1f}, metadata {leaks(p) or 'clean'}")
        return 0
    platform, device, start = sys.argv[1], sys.argv[2], int(sys.argv[3])
    fixture_sha = sha(FIXTURE)
    results = []
    with tempfile.TemporaryDirectory() as tmp:
        for p in (android if platform == "android" else ios)(device, start, tmp):
            if sha(p) == fixture_sha:
                continue
            ok, desc = judge(p, ref)
            print(("ok   " if ok else "FAIL ") + desc)
            results.append((ok, desc))
    if not results:
        print(f"EXPORT CHECK FAIL: no new export since {start} on {platform} {device}")
        return 1
    bad = [d for ok, d in results if not ok]
    if bad:
        print(f"EXPORT CHECK FAIL: {bad[0]}")
        return 1
    print(f"EXPORT CHECK PASS: {len(results)} watermarked, metadata-free {SIZE[0]}x{SIZE[1]} export(s)")
    return 0


if __name__ == "__main__":
    sys.exit(main())
