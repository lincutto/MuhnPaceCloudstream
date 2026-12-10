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
        # One Pace Wano 31–62 closed the 957–1033 stretch, so no consecutive edits in any arc skip story episodes.
        self.assertEqual([], [f"{g['after']} → {g['before']}: {g['missing_story']}" for g in self.report["gaps_between_edits"]])
        self.assertEqual("complete", self.arcs["Wano"]["status"])
        self.assertEqual("—", self.arcs["Wano"]["missing_story"])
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

    def test_filler_omitted_by_one_pace_is_not_missing(self):
        wano = self.arcs["Wano"]
        for filler in ("895", "896", "907"):
            self.assertNotIn(filler, wano["missing_story"].replace("–", ",").split(", "))
        self.assertEqual([], self.report["duplicate_coverage"])


if __name__ == "__main__":
    unittest.main()
