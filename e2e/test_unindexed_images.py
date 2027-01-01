"""The hidden-file setup checks the fixture's exact MediaStore location."""
from pathlib import Path
import sqlite3
import subprocess
import sys
import unittest
from unittest.mock import patch

sys.dont_write_bytecode = True
from setup import unindexed_images

REMOTE = "/sdcard/Documents/EasyWatermark files test/ewm-hidden-a.jpg"


class UnindexedImagesTest(unittest.TestCase):
    def test_exact_query_distinguishes_same_name_and_same_path_suffix(self):
        with sqlite3.connect(":memory:") as db:
            db.execute("CREATE TABLE image (_id INTEGER, _display_name TEXT, relative_path TEXT, _data TEXT)")
            db.executemany("INSERT INTO image VALUES (?,?,?,?)", [
                (1, "ewm-hidden-a.jpg", "Pictures/", "/storage/emulated/0/Pictures/ewm-hidden-a.jpg"),
                (2, "ewm-hidden-a.jpg", "Pictures/Other/Documents/EasyWatermark files test/",
                 "/storage/emulated/0/Pictures/Other/Documents/EasyWatermark files test/ewm-hidden-a.jpg"),
            ])

            def query(*args):
                command = args[-1]
                self.assertIn("content://media/external_primary/images/media", command)
                where = command.split('--where "', 1)[1].removesuffix('"')
                rows = db.execute("SELECT _id FROM image WHERE " + where).fetchall()
                out = "\n".join(f"Row: {i} _id={r[0]}" for i, r in enumerate(rows))
                return subprocess.CompletedProcess([], 0, out or "No result found.\n", "")

            with patch.object(unindexed_images, "adb", side_effect=query):
                unindexed_images.assert_unindexed("emulator", REMOTE)
                # A matching indexed row is detected even if its legacy _data is NULL.
                db.execute("INSERT INTO image VALUES (?,?,?,NULL)",
                           (3, "ewm-hidden-a.jpg", "Documents/EasyWatermark files test/"))
                with self.assertRaisesRegex(SystemExit, "expected an empty MediaStore"):
                    unindexed_images.assert_unindexed("emulator", REMOTE)

    def test_empty_query_passes(self):
        with patch.object(unindexed_images, "adb", return_value=subprocess.CompletedProcess(
            [], 0, "No result found.\n", ""
        )):
            unindexed_images.assert_unindexed("emulator", REMOTE)

    def test_failed_query_is_not_an_empty_result(self):
        with patch.object(unindexed_images, "adb", return_value=subprocess.CompletedProcess(
            [], 1, "", "provider unavailable"
        )):
            with self.assertRaises(subprocess.CalledProcessError):
                unindexed_images.assert_unindexed("emulator", REMOTE)
        with patch.object(unindexed_images, "adb", return_value=subprocess.CompletedProcess(
            [], 0, "Error while accessing provider\n", ""
        )):
            with self.assertRaisesRegex(SystemExit, "expected an empty MediaStore"):
                unindexed_images.assert_unindexed("emulator", REMOTE)

    def test_setup_marks_directory_before_staging_distinct_fixtures(self):
        empty = subprocess.CompletedProcess([], 0, "No result found.\n", "")
        with patch.object(unindexed_images, "adb", return_value=empty) as adb, \
                patch.object(sys, "argv", ["unindexed_images.py", "android", "emulator"]):
            unindexed_images.main()
            marker, push_a, query_a, push_b, query_b = [call.args for call in adb.call_args_list]
            self.assertIn(".nomedia", marker[-1])
            self.assertEqual(Path(push_a[-2]).name, "ewm-e2e-fixture.jpg")
            self.assertEqual(Path(push_b[-2]).name, "ewm-e2e-fixture-b.jpg")
            self.assertTrue(push_a[-1].endswith("/ewm-hidden-a.jpg"))
            self.assertTrue(push_b[-1].endswith("/ewm-hidden-b.jpg"))
            self.assertIn("_display_name='ewm-hidden-a.jpg' AND relative_path='Documents/EasyWatermark files test/'", query_a[-1])
            self.assertIn("_display_name='ewm-hidden-b.jpg' AND relative_path='Documents/EasyWatermark files test/'", query_b[-1])
