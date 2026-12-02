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
        self.assertEqual(["Muhn Pace Enma → Muhn Pace Robin and Her Friends: 957–1028, 1031–1033"],
                         [f"{g['after']} → {g['before']}: {g['missing_story']}" for g in self.report["gaps_between_edits"]])
        self.assertEqual("1141–1155", self.arcs["Egghead"]["unedited_story"])
        self.assertTrue(any("8ZxdEP7k" in x for x in self.report["catalogue_unavailable"]))
        # Whisky Peak has no English-dub fan edit at all, so it must not appear integrable.
        self.assertEqual([], self.arcs["Whisky Peak"]["integrable"])

    def test_filler_omitted_by_one_pace_is_not_missing(self):
        wano = self.arcs["Wano"]
        for filler in ("895", "896", "907"):
            self.assertNotIn(filler, wano["missing_story"].replace("–", ",").split(", "))
        self.assertEqual([], self.report["duplicate_coverage"])


if __name__ == "__main__":
    unittest.main()
