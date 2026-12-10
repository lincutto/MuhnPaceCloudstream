"""The offline coverage audit must keep flagging real story gaps and stop flagging filled ones."""
import unittest

from scripts.audit_coverage import audit


class CoverageAuditChecks(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.report = audit()
        cls.arcs = {a["arc"]: a for a in cls.report["arcs"]}

    def test_reverie_and_opening_wano_are_covered(self):
        self.assertEqual("complete", self.arcs["Reverie"]["status"])
        wano_missing = [u["release"] for u in self.arcs["Wano"]["missing_one_pace_edits"]]
        for number in range(1, 5):
            self.assertNotIn(f"One Pace Wano {number:02}", wano_missing)

    def test_known_gaps_stay_visible(self):
        # One Pace Wano 40–62 closed 971–1034. Wano 31–39 (957–970) exist only as 720p dubs, below the 1080p minimum.
        self.assertEqual(["Muhn Pace Enma → One Pace Oden Was Meant to Boil: 957–970"],
                         [f"{g['after']} → {g['before']}: {g['missing_story']}" for g in self.report["gaps_between_edits"]])
        wano = self.arcs["Wano"]
        self.assertEqual("957–970", wano["missing_story"])
        self.assertEqual([], wano["integrable"])
        self.assertEqual([f"One Pace Wano {n}" for n in range(31, 40)], [u["release"] for u in wano["below_minimum_quality"]])
        self.assertEqual("1141–1155", self.arcs["Egghead"]["unedited_story"])
        # Both deleted Muhn Pace files stay listed as unavailable, with the One Pace edit that stands in for them.
        self.assertEqual(
            ["Fish-Man Island: Muhn Pace 10,000 Meters Under the Sea (A7NRZuaf, 526–527)"
             " — replaced by One Pace 10,000 Meters Under the Sea",
             "Wano: Muhn Pace Robin and Her Friends (8ZxdEP7k, 1034–1036) — replaced by One Pace The Ham"],
            self.report["catalogue_unavailable"])
        self.assertEqual("523–525", self.arcs["Fishman Island"]["missing_story"])
        # Whisky Peak has no English-dub fan edit at all, so it must not appear integrable.
        self.assertEqual([], self.arcs["Whisky Peak"]["integrable"])

    def test_dubs_below_1080p_are_never_integrable(self):
        for arc in self.report["arcs"]:
            for unit in arc["integrable"]:
                self.assertIn("1080p", unit["english_dub"], unit["release"])
            for unit in arc["below_minimum_quality"]:
                self.assertNotIn("1080p", unit["english_dub"], unit["release"])

    def test_filler_omitted_by_one_pace_is_not_missing(self):
        wano = self.arcs["Wano"]
        for filler in ("895", "896", "907"):
            self.assertNotIn(filler, wano["missing_story"].replace("–", ",").split(", "))
        self.assertEqual([], self.report["duplicate_coverage"])


if __name__ == "__main__":
    unittest.main()
