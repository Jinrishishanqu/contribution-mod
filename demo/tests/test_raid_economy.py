"""Checks for the field economy model, independent of a running Minecraft instance."""

import random
import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "tools"))
import raid_economy as m


class SearchTest(unittest.TestCase):
    def setUp(self):
        self.run0 = m.Run("depot", 0, ("a",), ("a", "c", "b", "c", "kit"))
        self.price = dict(a=10, b=20, c=40, kit=90)

    def test_budget_and_search(self):
        self.assertEqual(["a"], m.loot(self.run0, 10, 0, random.Random(1), self.price, set()))
        self.assertEqual(
            ["a", "kit", "c", "c"], m.loot(self.run0, 4, 1, random.Random(1), self.price, set())
        )
        self.assertEqual(["a"], m.loot(self.run0, 1, 1, random.Random(1), self.price, set()))

    def test_single_use(self):
        # An already consumed item cannot be sold. A reusable device is still carried.
        run = m.Run("depot", 0, ("a",), ("kit",))

        class Used:
            @staticmethod
            def random():
                return 0.01

        self.assertEqual(["a"], m.loot(run, 10, 1, Used(), self.price, {"kit"}))
        self.assertEqual(["a", "kit"], m.loot(run, 10, 1, Used(), self.price, set()))

    def test_parts_are_primary_and_reachable(self):
        recipes = {"a": "SCAN", "c": "PASS", "b": "SNARE", "kit": "DRILL"}
        self.assertIsNone(m.way_back(self.run0, recipes, self.price))
        run = m.Run("frost", 0, ("a", "kit", "c", "b", "b"), ())
        self.assertEqual("b", m.way_back(run, recipes, self.price))

    def test_compare_rejects_different_attendance(self):
        with self.assertRaises(AssertionError):
            m.compare(m.Trial("test"), [{"runs": 8}], [{"runs": 7}])


@unittest.skipUnless(m.ROUTES.exists(), "Generate paired Java samples via exportRaidEconomy.")
class FieldReportTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.t = m.load()

    def test_cardinality_and_prices(self):
        self.assertEqual(36864, sum(map(len, self.t.samples)))
        self.assertEqual(65, sum(bool(v) for v in self.t.buy.values()))
        self.assertEqual(self.t.buy["scout"], self.t.first)
        for g, n in self.t.buy.items():
            if n:
                self.assertLess(self.t.sale[g], n)

    def test_workshop_counterfactual_keeps_common_rolls(self):
        self.assertEqual(30, len(self.t.parts))
        base = m.replay(20341, m.Trial("usual"), self.t)
        trials = [m.Trial("way back", workshop=0.5, safety=s) for s in (0, 0.08)]
        for case in trials:
            result = m.replay(20341, case, self.t)
            self.assertEqual(base["runs"], result["runs"])
            self.assertEqual(base["mau28"], result["mau28"])
            self.assertGreater(result["eligible"], result["workshop_uses"])
            self.assertGreaterEqual(result["workshop_uses"], result["used_on_wins"])
            self.assertGreaterEqual(result["used_on_wins"], result["direct_saves"])
            self.assertEqual(case.safety > 0, result["direct_saves"] > 0)
            self.assertGreater(result["forgone_value"], 0)
            self.assertLessEqual(result["forgone_value"], result["salvage_cost"])
            self.assertEqual(result["game_in"] + result["from_exchange"] - result["spent"], result["net"])
        with self.assertRaises(ValueError):
            m.replay(20341, m.Trial("unearned", safety=0.15), self.t)

    def test_replay_and_accounting(self):
        case = m.Trial("test", guided=0.45)
        run = m.replay(20341, case, self.t)
        self.assertEqual(run, m.replay(20341, case, self.t))
        self.assertEqual(run["game_in"] + run["from_exchange"] - run["spent"], run["net"])
        self.assertAlmostEqual(run["net"] + run["reserves"], run["liquid_per_run"] * run["runs"])
        old = m.replay(20341, case, m.reference(self.t))
        self.assertEqual(run["runs"], old["runs"])
        self.assertEqual(run["mau28"], old["mau28"])
        self.assertEqual(
            0, m.replay(20341, m.Trial("closed", allow=False), self.t)["from_exchange"]
        )


if __name__ == "__main__":
    unittest.main()
