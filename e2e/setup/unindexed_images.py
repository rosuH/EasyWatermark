"""Stage distinct image files outside the indexed gallery on the Android test device."""
from pathlib import Path
import sys

sys.dont_write_bytecode = True
sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from prepare_media import adb, FIXTURES


def assert_unindexed(device, remote):
    relative, filename = remote.removeprefix("/sdcard/").rsplit("/", 1)
    rows = adb(device, "shell", "content query --uri content://media/external_primary/images/media "
               f"--projection _id --where \"_display_name='{filename}' AND relative_path='{relative}/'\"")
    rows.check_returncode()
    if rows.stdout.strip() != "No result found.":
        raise SystemExit(f"{remote}: expected an empty MediaStore image query, got {rows.stdout!r}")


def main():
    _, device = sys.argv[1:]
    folder = "/sdcard/Documents/EasyWatermark files test"
    # Make the marker before the images. Different fixture pixels catch a
    # regression which exports the first image twice.
    adb(device, "shell", f"mkdir -p '{folder}' && touch '{folder}/.nomedia'").check_returncode()
    for filename, fixture in (("ewm-hidden-a.jpg", "ewm-e2e-fixture.jpg"),
                              ("ewm-hidden-b.jpg", "ewm-e2e-fixture-b.jpg")):
        remote = f"{folder}/{filename}"
        adb(device, "push", str(Path(FIXTURES) / fixture), remote).check_returncode()
        assert_unindexed(device, remote)


if __name__ == "__main__":
    main()
