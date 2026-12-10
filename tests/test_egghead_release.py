"""Cross-check the source review and the artwork actually delivered for those files."""
import csv
import hashlib
import json
import subprocess
from pathlib import Path
import unittest

from scripts.audit_episode_artwork import inspect, near_duplicates
from scripts.prepare_egghead_releases import BELOW_MINIMUM_EXCEPTIONS, GAP_MANIFEST, GAP_REVIEW, REVIEW, anime_episodes

ROOT = Path(__file__).resolve().parents[1]


class EggheadReleaseChecks(unittest.TestCase):
    def test_every_reviewed_file_has_one_distinct_decodable_still(self):
        with REVIEW.open(newline="", encoding="utf-8") as source:
            rows = [r for r in csv.DictReader(source) if r["native_review"] == "verified"]
        images = json.loads((ROOT / "assets/egghead/manifest.json").read_text())["images"]
        self.assertCountEqual([r["pixeldrain_file_id"] for r in rows], [r["file_id"] for r in images])
        for image in images:
            self.assertEqual(f"assets/egghead/episodes/{image['file_id']}.jpg", image["file"])
            decoded = inspect(ROOT / image["file"])
            self.assertEqual("JPEG", decoded["format"])
            self.assertEqual((480, 270), (decoded["width"], decoded["height"]))
            self.assertEqual(image["sha256"], decoded["sha256"])
            self.assertEqual(image["dhash"], decoded["dhash"])
            self.assertGreater(decoded["stddev_luma"], 10)
            self.assertGreater(decoded["mean_luma"], 10)
        old = json.loads((ROOT / "assets/phase4b/manifest.json").read_text())["images"]
        self.assertEqual([], near_duplicates(images + [r for r in old if r["role"] == "episode_thumbnail"]))

    def test_gap_fills_have_distinct_pinned_stills_and_cover_their_ranges(self):
        with GAP_REVIEW.open(newline="", encoding="utf-8") as source:
            rows = [r for r in csv.DictReader(source) if r["native_review"] == "verified"]
        self.assertEqual([("9", "1")] + [("15", str(n)) for n in (1, 2, 3)]
                         + [("16", str(n)) for n in [1, 2, 3, 4] + list(range(31, 63)) + [63]],
                         [(r["season"], r["position"]) for r in rows])
        images = {i["file_id"]: i for i in json.loads(GAP_MANIFEST.read_text())["images"]}
        self.assertEqual(sorted(r["pixeldrain_file_id"] for r in rows), sorted(images))
        for row in rows:
            # Every catalogue file is an English dub of at least 1080p, except the named Wano 31–39 exceptions.
            if f"{row['season']}/{row['position']}" in BELOW_MINIMUM_EXCEPTIONS:
                self.assertEqual(720, int(row["video_height"]), row["release"])
            else:
                self.assertGreaterEqual(int(row["video_height"]), 1080, row["release"])
            self.assertIn("spoken English", row["audio_evidence"])
            image = images[row["pixeldrain_file_id"]]
            self.assertIn("[En Dub]", row["filename"])
            self.assertEqual(row["thumbnail_frame_seconds"], image["frame_seconds"])
            self.assertEqual(f"assets/expansion/episodes/{image['file_id']}.jpg", image["file"])
            decoded = inspect(ROOT / image["file"])
            self.assertEqual(("JPEG", 480, 270), (decoded["format"], decoded["width"], decoded["height"]))
            self.assertEqual((image["sha256"], image["dhash"]), (decoded["sha256"], decoded["dhash"]))
            self.assertGreater(decoded["stddev_luma"], 10)
            # The poster URL is pinned to artwork_commit, so that commit must hold this exact still.
            # A shallow CI checkout lacks older commits; any full clone must have them.
            pinned = subprocess.run(["git", "show", f"{row['artwork_commit']}:{image['file']}"],
                                    cwd=ROOT, capture_output=True)
            if pinned.returncode == 0:
                self.assertEqual(image["sha256"], hashlib.sha256(pinned.stdout).hexdigest())
            else:
                shallow = subprocess.run(["git", "rev-parse", "--is-shallow-repository"], cwd=ROOT,
                                         capture_output=True, text=True, check=True).stdout.strip()
                self.assertEqual("true", shallow, f"{row['artwork_commit']} does not hold {image['file']}")

        def covered(*keys):
            return {int(n) for r in rows if (r["season"], r["position"]) in keys
                    for n in anime_episodes(r["editor_anime_episodes"]).split(", ")}
        opening = {("15", "1"), ("15", "2"), ("15", "3"), ("16", "1"), ("16", "2"), ("16", "3"), ("16", "4")}
        self.assertEqual(set(range(878, 900)) - {895, 896}, covered(*opening))
        # One Pace Wano 31–62 fill 957–1034 except the two recap episodes One Pace leaves out. Wano 31–39
        # (957–971) are 720p-only dubs, included by owner decision as the one named exception to the 1080p minimum.
        middle = {(str(16), str(n)) for n in range(31, 63)}
        self.assertEqual(set(range(957, 1035)) - {1029, 1030}, covered(*middle))
        self.assertEqual({f"16/{n}" for n in range(31, 40)}, BELOW_MINIMUM_EXCEPTIONS)
        self.assertEqual({f"{r['season']}/{r['position']}" for r in rows if int(r["video_height"]) < 1080},
                         BELOW_MINIMUM_EXCEPTIONS)
        self.assertEqual(32, len({r["pixeldrain_file_id"] for r in rows if (r["season"], r["position"]) in middle}))
        # Replacements for the deleted Muhn Pace Fish-Man Island 03 and Wano 71.
        self.assertEqual({526, 527}, covered(("9", "1")))
        self.assertEqual({1034, 1035, 1036}, covered(("16", "63")))
        egghead = json.loads((ROOT / "assets/egghead/manifest.json").read_text())["images"]
        old = json.loads((ROOT / "assets/phase4b/manifest.json").read_text())["images"]
        self.assertEqual([], near_duplicates(list(images.values()) + egghead
                                             + [r for r in old if r["role"] == "episode_thumbnail"]))

    def test_discontinuous_coverage_survives_embedding(self):
        self.assertEqual("1108, 1110, 1111", anime_episodes("1108, 1110–1111"))
        self.assertEqual("955", anime_episodes("955–955"))
        for label in ("", "0", "1108, 1111–1110", "1108, 1108"):
            with self.subTest(label=label), self.assertRaises(ValueError):
                anime_episodes(label)
