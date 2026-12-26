#!/usr/bin/env python3
"""Setup for journeys that need two distinct photos: fixtures A (2099) and B (2098) in the library.

usage: media_ab.py android|ios <serial|udid>      (see e2e/prepare_media.py)
"""
import os, sys

sys.dont_write_bytecode = True
sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
from prepare_media import prepare  # noqa: E402


def main():
    platform, device = sys.argv[1], sys.argv[2]
    err = prepare(platform, device, with_b=True)
    print(f"PREPARE MEDIA A+B {'FAIL: ' + err if err else 'OK'} ({platform} {device})")
    return 1 if err else 0


if __name__ == "__main__":
    sys.exit(main())
