#!/usr/bin/env python3
"""Regenerate the e2e fixtures (macOS: stdlib + `sips`).  usage: make_fixture.py

ewm-e2e-fixture.jpg (A, the export oracle's reference) and ewm-e2e-fixture-b.jpg (B: same size,
blocks in reverse order, capture date 2098-06-15, so pickers label it "... 2098 ..." and a flow can
pick it as a second, distinct photo: add-more, sticker import).

1200x900 JPEG of 4x3 flat colour blocks (300x300 each, mid tones so a light or dark watermark
shows on every block), carrying EXIF that the app must strip (ADR-0009):
  IFD0 Make/Model, Exif DateTimeOriginal 2099:01:01 00:00:00 +00:00, GPS 1°N 1°E.
The far-future capture date makes the fixture sort first in "newest first" pickers and gives it a
stable label ("... 2099 ...") that the flows select by, so a previous run's export is never picked.
check_export.py imports BLOCKS/SIZE from here to compare block interiors only.
"""
import os, struct, subprocess, sys, tempfile

SIZE = (1200, 900)
BLOCK = 300
# Row-major 4x3 grid, RGB.
BLOCKS = [
    (200, 80, 80), (80, 160, 90), (70, 110, 190), (190, 150, 60),
    (150, 80, 170), (60, 150, 160), (170, 110, 90), (110, 110, 120),
    (90, 170, 130), (180, 90, 130), (120, 140, 70), (90, 90, 160),
]
HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, "ewm-e2e-fixture.jpg")
OUT_B = os.path.join(HERE, "ewm-e2e-fixture-b.jpg")
DATE = b"2099:01:01 00:00:00\0"
DATE_B = b"2098:06:15 12:00:00\0"
# Android's media scanner drops DateTimeOriginal without an offset unless it is within a day of the
# file's mtime, so the offset is what makes MediaStore.datetaken (and the picker label) 2099.
OFFSET = b"+00:00\0"


def block_of(x, y):
    return BLOCKS[(y // BLOCK) * (SIZE[0] // BLOCK) + x // BLOCK]


def bmp_bytes(pixel=block_of):
    """24-bit BMP of SIZE; pixel(x, y) -> (r, g, b). test_verify.py passes a stand-in watermark."""
    w, h = SIZE
    row_pad = (4 - (w * 3) % 4) % 4
    rows = []
    for y in range(h - 1, -1, -1):  # bottom-up
        rows.append(b"".join(bytes((b, g, r)) for r, g, b in (pixel(x, y) for x in range(w))) + b"\0" * row_pad)
    data = b"".join(rows)
    header = b"BM" + struct.pack("<IHHI", 54 + len(data), 0, 0, 54)
    info = struct.pack("<IiiHHIIiiII", 40, w, h, 1, 24, 0, len(data), 2835, 2835, 0, 0)
    return header + info + data


def ifd(entries, base, extra_offset):
    """entries: [(tag, type, count, payload bytes)]; returns (ifd bytes, data bytes). Big-endian."""
    entries = sorted(entries)
    data = b""
    out = struct.pack(">H", len(entries))
    data_start = base + 2 + 12 * len(entries) + 4 + extra_offset
    for tag, typ, count, payload in entries:
        if len(payload) <= 4:
            out += struct.pack(">HHI", tag, typ, count) + payload.ljust(4, b"\0")
        else:
            out += struct.pack(">HHII", tag, typ, count, data_start + len(data))
            data += payload + (b"\0" if len(payload) % 2 else b"")
    return out + struct.pack(">I", 0), data


def block_of_b(x, y):
    return BLOCKS[len(BLOCKS) - 1 - (y // BLOCK) * (SIZE[0] // BLOCK) - x // BLOCK]


def exif_app1(date=DATE):
    rat = lambda *v: b"".join(struct.pack(">II", n, 1) for n in v)
    exif = [(0x9003, 2, len(date), date), (0x9004, 2, len(date), date), (0x9011, 2, len(OFFSET), OFFSET)]
    gps = [(0x0000, 1, 4, bytes((2, 3, 0, 0))), (0x0001, 2, 2, b"N\0"), (0x0002, 5, 3, rat(1, 0, 0)),
           (0x0003, 2, 2, b"E\0"), (0x0004, 5, 3, rat(1, 0, 0))]
    make, model = b"EWM-E2E\0", b"fixture\0"
    # Layout: header(8) | IFD0 + data | ExifIFD + data | GPS IFD + data
    ifd0_len = lambda e_off, g_off: ifd([(0x010F, 2, len(make), make), (0x0110, 2, len(model), model),
                                         (0x8769, 4, 1, struct.pack(">I", e_off)),
                                         (0x8825, 4, 1, struct.pack(">I", g_off))], 8, 0)
    a, b = ifd0_len(0, 0)
    e_off = 8 + len(a) + len(b)
    ea, eb = ifd(exif, e_off, 0)
    g_off = e_off + len(ea) + len(eb)
    ga, gb = ifd(gps, g_off, 0)
    a, b = ifd0_len(e_off, g_off)
    tiff = b"MM\0*" + struct.pack(">I", 8) + a + b + ea + eb + ga + gb
    body = b"Exif\0\0" + tiff
    return b"\xff\xe1" + struct.pack(">H", len(body) + 2) + body


def write(out_path, pixel, date):
    with tempfile.TemporaryDirectory() as d:
        bmp, jpg = os.path.join(d, "f.bmp"), os.path.join(d, "f.jpg")
        open(bmp, "wb").write(bmp_bytes(pixel))
        subprocess.run(["sips", "-s", "format", "jpeg", "-s", "formatOptions", "95", bmp, "--out", jpg],
                       check=True, capture_output=True)
        raw = open(jpg, "rb").read()
    assert raw[:2] == b"\xff\xd8"
    # Drop any APP1 sips wrote, then insert ours right after SOI (after APP0/JFIF if present).
    pos, segs = 2, []
    while raw[pos] == 0xFF and raw[pos + 1] in range(0xE0, 0xF0):
        n = struct.unpack(">H", raw[pos + 2:pos + 4])[0]
        segs.append(raw[pos:pos + 2 + n]); pos += 2 + n
    keep = [s for s in segs if s[1] != 0xE1]
    out = raw[:2] + b"".join(keep[:1]) + exif_app1(date) + b"".join(keep[1:]) + raw[pos:]
    open(out_path, "wb").write(out)
    print(f"wrote {out_path} ({len(out)} bytes)")


def main():
    write(OUT, block_of, DATE)
    write(OUT_B, block_of_b, DATE_B)


if __name__ == "__main__":
    sys.exit(main())
