#!/usr/bin/env python3
"""Store-capture app state for the Play emulator and App Store simulator runs.

  seed-state.py prefs <out.preferences_pb>
      Write the watermark config the v5 set shows: "© rosu · 2026", bold,
      white, tiled; size 56 with tight gaps so the mark still reads in a
      framed 1080×1920 store tile and tiles 3×4 over the photo.
      EWM_MARK_SIZE / EWM_MARK_HGAP / EWM_MARK_VGAP override.
  seed-state.py templates <ewm-db> <en-US|zh-CN|zh-TW|ja>
      Replace the Template rows with the two the v5 template tile shows
      (signature + ID purpose), newest first, then fold the WAL into the db.

Play pulls / pushes the files with `adb shell run-as`; goldie/capture-store.sh
copies them into the iOS simulator app container (Documents/).
"""
from __future__ import annotations

import os
import sqlite3
import struct
import sys
from pathlib import Path

sys.dont_write_bytecode = True  # no __pycache__ next to the tracked template
sys.path.insert(0,str(Path(__file__).resolve().parents[1] / "docs/release/assets/store-template"))
import edit_prefs  # noqa: E402

K = "sp_water_mark_config_key"
PREFS = [
    (f"{K}_text", "str", "© rosu · 2026"),
    (f"{K}_text_size", "float", float(os.environ.get("EWM_MARK_SIZE", 56))),
    (f"{K}_alpha", "int", 190),
    (f"{K}_horizon_gap", "int", int(os.environ.get("EWM_MARK_HGAP", 10))),
    (f"{K}_vertical_gap", "int", int(os.environ.get("EWM_MARK_VGAP", 20))),
    (f"{K}_degree", "float", 315.0),
    (f"{K}_watermark_mode", "int", 0),  # Text
    (f"{K}_text_color", "int", 0xFFFFFFFFFFFFFFFF),  # 0xFFFFFFFF as a negative int32 varint
    (f"{K}_text_typeface", "int", 2),  # Bold
    (f"{K}_text_style", "int", 0),  # Fill
    (f"{K}_tile_model", "int", 1),  # REPEAT (tiled); 0 is a single mark
]

TEMPLATES = {
    # Oldest first; the list shows the newest on top.
    "en-US": ["For XX application only\nInvalid for any other use", "© rosu · 2026"],
    "zh-CN": ["仅供xx\n申办xxx之用", "© rosu · 2026"],  # two lines: a third is cut to "…"
    # iOS App Store set only. zh-TW reuses the app's shipped zh-TW default mark text;
    # ja ships no localized mark or template, so it shows the English pair (as the app would).
    "zh-TW": ["👋圖片僅供測試，請勿作其他用途", "© rosu · 2026"],
    "ja": ["For XX application only\nInvalid for any other use", "© rosu · 2026"],
}


def write_prefs(out: Path) -> None:
    entries = []
    for key, typ, val in PREFS:
        if typ == "str":
            enc = edit_prefs.encode_field(5, 2, str(val).encode())
        elif typ == "float":
            enc = edit_prefs.encode_field(2, 5, struct.pack("<f", float(val)))
        else:
            enc = edit_prefs.encode_field(3, 0, int(val))
        entries.append([key, enc])
    edit_prefs.save(str(out), entries)


def write_templates(db: Path, locale: str) -> None:
    con = sqlite3.connect(db)
    con.execute("DELETE FROM Template")
    t = 1787300000000
    for i, content in enumerate(TEMPLATES[locale]):
        con.execute(
            "INSERT INTO Template(content, creation_date, last_modified_date) VALUES (?, ?, ?)",
            (content, t + i * 60000, t + i * 60000),
        )
    con.commit()
    con.execute("PRAGMA wal_checkpoint(TRUNCATE)")
    con.close()


def main() -> None:
    if len(sys.argv) >= 3 and sys.argv[1] == "prefs":
        write_prefs(Path(sys.argv[2]))
    elif len(sys.argv) == 4 and sys.argv[1] == "templates":
        write_templates(Path(sys.argv[2]), sys.argv[3])
    else:
        raise SystemExit(__doc__)


if __name__ == "__main__":
    main()
