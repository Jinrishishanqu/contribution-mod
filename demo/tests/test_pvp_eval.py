"""自动评测脚本（tools/evaluate.py）的回归测试。"""

from __future__ import annotations

import contextlib
import io
import json
import sys
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
for path in (ROOT, ROOT / "tools"):
    if str(path) not in sys.path:
        sys.path.insert(0, str(path))

import evaluate
import eval_simulations
from pvp_engine import Game


def _perfect_metrics() -> dict:
    return {
        "pvpValueShare": 0.70,
        "shares": {"arena": 0.40, "peer": 0.30, "system": 0.30},
        "mixDeviation": 0.0,
        "arenaActiveRate": 1.0,
        "peerActiveRate": 1.0,
        "systemActiveRate": 1.0,
        "avgArenaEntriesPerDay": 4.0,
        "avgPeerTradesPerDay": 2.0,
        "avgSystemFillsPerDay": 1.0,
        "worstPlayerReturnPct": 0.0,
        "severeLossPlayerRate": 0.0,
        "giniMean": 0.0,
        "giniMax": 0.0,
        "insolventPlayers": 0,
        "invariantFailureCount": 0,
    }


def _perfect_checks() -> dict:
    return {
        "actualRatioBar": True,
        "ratioShares": True,
        "roomListUi": True,
        "modalA11y": 3.0,
        "liveRegion": True,
        "mobileActionBar": True,
        "securityHeaders": 5,
        "roomListApi": True,
        "pythonTests": True,
        "docsLinks": True,
        "apiBoundaries": True,
        "evalHarness": True,
        "baselineComparison": True,
        "deterministicScenarios": True,
        "validationComplete": True,
    }


class PvpEvaluationTests(unittest.TestCase):
    def test_module_stats_match_reports_and_reset(self) -> None:
        game = Game(seed=101)
        host = game.add_player("台账核对员", host=True)
        game.fill_simulated_players()
        game.configure_autopilot(host.id, True)
        game.reset(host.id, seed=101)
        totals = {"arena": 0, "peer": 0, "system": 0}
        days = 5
        for _ in range(days):
            report = game.close_day(reason="test", closed_by="测试")
            totals["arena"] += report["arena"]["pool"]
            totals["peer"] += sum(t["qty"] * t["price"] for t in report["peerTrades"])
            totals["system"] += sum(f["gross"] for f in report["systemFills"])
        view = game.view_for(host.id)
        stats = view["moduleStats"]
        self.assertEqual(stats["days"], days)
        self.assertEqual(stats["arenaValue"], totals["arena"])
        self.assertEqual(stats["peerValue"], totals["peer"])
        self.assertEqual(stats["systemValue"], totals["system"])
        self.assertEqual(stats["totalValue"], sum(totals.values()))
        self.assertEqual(stats["pvpValue"], totals["arena"] + totals["peer"])
        self.assertAlmostEqual(sum(stats["shares"].values()), 1.0, places=3)
        self.assertAlmostEqual(stats["pvpShare"], stats["pvpValue"] / stats["totalValue"], places=3)
        self.assertEqual(view["rules"]["arenaTarget"], {"arena": 0.40, "peer": 0.30, "system": 0.30})
        self.assertEqual(view["rules"]["pvpTargetShare"], 0.70)

        # 重开演示后累计结构重新从零开始，不会把上一轮的成交带进新房间。
        game.reset(host.id, seed=202)
        fresh = game.view_for(host.id)["moduleStats"]
        self.assertEqual(fresh["days"], 0)
        self.assertEqual(fresh["totalValue"], 0)
        self.assertEqual(fresh["pvpShare"], 0.0)

    def test_default_scenarios_stay_near_70_30_structure_and_invariants(self) -> None:
        result = eval_simulations.evaluate(seeds=(101, 202, 303, 404), days=24)
        aggregate = result["aggregate"]
        # 目标：PvP 价值占比约 70%，三类玩法都保持活跃，不把系统盘做成主战场。
        self.assertGreaterEqual(aggregate["pvpValueShare"], 0.68)
        self.assertLessEqual(aggregate["pvpValueShare"], 0.78)
        self.assertLess(aggregate["mixDeviation"], 0.06)
        self.assertGreater(aggregate["peerActiveRate"], 0.9)
        self.assertGreater(aggregate["arenaActiveRate"], 0.95)
        self.assertGreater(aggregate["systemActiveRate"], 0.9)
        # 长期健康：无资金/持仓为负，无破产，不出现大面积严重亏损，指数不过度漂移。
        self.assertEqual(aggregate["invariantFailureCount"], 0)
        self.assertEqual(aggregate["insolventPlayers"], 0)
        self.assertEqual(aggregate["severeLossPlayerRate"], 0.0)
        self.assertGreater(aggregate["worstPlayerReturnPct"], -30.0)
        self.assertLess(aggregate["indexAbsDeviationMax"], 0.15)
        self.assertEqual(len(result["byScenario"]), 3)

    def test_rubric_weights_are_consistent_and_capped(self) -> None:
        score = evaluate.compute_score(_perfect_metrics(), _perfect_checks())
        self.assertEqual(score["max"], 100)
        self.assertEqual(sum(item["weight"] for item in score["dimensions"]), 100)
        for item in score["dimensions"]:
            self.assertGreaterEqual(item["score"], 0.0, item["id"])
            self.assertLessEqual(item["score"], item["weight"], item["id"])
            self.assertIsInstance(item["details"], dict)
        self.assertAlmostEqual(score["total"], 100.0)
        # 体验分权重是 15：真实结构条 4 + 分模块 2 + 房间列表 4 + 弹层 2 + live 1 + 手机栏 2。
        ux = evaluate.score_ux(_perfect_checks())
        self.assertEqual(ux["score"], 15.0)
        self.assertEqual(ux["weight"], 15)
        # 基线按同一套权重回填，且必须明显低于当前完整方案。
        baseline = evaluate.load_baseline()
        self.assertLess(baseline["score"]["total"], score["total"])
        self.assertTrue(all(0 <= d["score"] <= d["weight"] for d in baseline["score"]["dimensions"]))

    def test_structure_target_tolerance_and_zero_tail(self) -> None:
        cases = [(0.70, 25.0), (0.72, 25.0), (0.68, 25.0), (0.62, 6.25), (0.60, 0.0), (0.50, 0.0), (0.80, 0.0)]
        for pvp, expected in cases:
            with self.subTest(pvp=pvp):
                result = evaluate.score_structure({"pvpValueShare": pvp})
                self.assertEqual(result["score"], expected)
        self.assertEqual(evaluate.score_structure({"pvpValueShare": 0.62})["details"]["deviationPt"], 8.0)

    def test_participation_and_health_penalize_excess_and_tail_risk(self) -> None:
        base = evaluate.score_participation(_perfect_metrics())
        self.assertEqual(base["score"], 15.0)
        crowded = evaluate.score_participation({**_perfect_metrics(), "avgSystemFillsPerDay": 4.2})
        self.assertLess(crowded["score"], base["score"])
        thin = evaluate.score_participation({**_perfect_metrics(), "peerActiveRate": 0.0})
        self.assertLess(thin["score"], base["score"])

        healthy = evaluate.score_health(_perfect_metrics())
        self.assertEqual(healthy["score"], 20.0)
        risky = evaluate.score_health({**_perfect_metrics(), "worstPlayerReturnPct": -35.0,
                                       "severeLossPlayerRate": 0.08, "giniMean": 0.15,
                                       "insolventPlayers": 1, "invariantFailureCount": 1})
        self.assertEqual(risky["score"], 0.0)

    def test_eval_simulations_is_deterministic_and_reconciles(self) -> None:
        first = eval_simulations.evaluate(seeds=[101, 202], days=6)
        second = eval_simulations.evaluate(seeds=[101, 202], days=6)
        self.assertEqual(first["aggregate"], second["aggregate"])
        agg = first["aggregate"]
        self.assertEqual(agg["invariantFailureCount"], 0)
        self.assertEqual(agg["insolventPlayers"], 0)
        shares = agg["shares"]
        self.assertAlmostEqual(shares["arena"] + shares["peer"] + shares["system"], 1.0, places=2)
        self.assertAlmostEqual(agg["pvpValueShare"], shares["arena"] + shares["peer"], places=4)
        self.assertGreater(sum(agg["totals"].values()), 0)
        for key in ("solo_sims", "duo_sims", "five_humans"):
            self.assertIn(key, first["byScenario"])

    def test_static_quality_gates_and_docs(self) -> None:
        checks = evaluate.static_checks(validate_docs=True)
        self.assertTrue(checks["actualRatioBar"])
        self.assertTrue(checks["ratioShares"])
        self.assertTrue(checks["roomListUi"])
        self.assertGreaterEqual(float(checks["modalA11y"]), 2.0)
        self.assertTrue(checks["liveRegion"])
        self.assertTrue(checks["mobileActionBar"])
        self.assertTrue(checks["evalHarness"])
        self.assertTrue(checks["baselineComparison"])
        self.assertTrue(checks["deterministicScenarios"])
        self.assertTrue(checks["validationComplete"])
        self.assertTrue(checks["docsLinks"], checks["docsLinksDetail"])

        links = evaluate.check_markdown_links()
        self.assertTrue(links["ok"], links["broken"])
        self.assertGreater(links["checked"], 20)

    def test_runtime_probe_checks_real_server(self) -> None:
        result = evaluate.run_runtime_checks()
        self.assertIsNone(result["error"])
        self.assertEqual(result["securityHeaders"], 5, result)
        self.assertTrue(result["roomListApi"], result)
        self.assertTrue(result["apiBoundaries"], result)
        self.assertEqual(result["securityHeadersDetail"]["pageStatus"], 200)

    def test_main_writes_timestamped_json_markdown_and_latest(self) -> None:
        with tempfile.TemporaryDirectory() as temp_dir:
            argv = [
                "evaluate.py", "--quick", "--days", "6", "--no-stress",
                "--skip-tests", "--report-dir", temp_dir,
            ]
            output = io.StringIO()
            with contextlib.redirect_stdout(output):
                old_argv = sys.argv
                try:
                    sys.argv = argv
                    code = evaluate.main()
                finally:
                    sys.argv = old_argv
            self.assertEqual(code, 0, output.getvalue())
            folder = Path(temp_dir)
            reports = sorted(folder.glob("eval-*.json"))
            self.assertEqual(len(reports), 1)
            self.assertEqual(len(list(folder.glob("eval-*.md"))), 1)
            self.assertTrue((folder / "latest.json").exists())
            self.assertTrue((folder / "latest.md").exists())
            report = json.loads((folder / "latest.json").read_text(encoding="utf-8"))
            self.assertEqual(report["schemaVersion"], 1)
            self.assertEqual(report["settings"]["days"], 6)
            self.assertEqual(report["settings"]["seeds"], evaluate.FAST_SEEDS)
            self.assertIsNone(report["simulation"]["stressAggregate"])
            self.assertTrue(report["tests"]["python"]["skipped"])
            self.assertEqual(len(report["score"]["dimensions"]), 6)
            self.assertEqual(sum(d["weight"] for d in report["score"]["dimensions"]), 100)
            for item in report["score"]["dimensions"]:
                self.assertLessEqual(item["score"], item["weight"], item["id"])
            self.assertIn("delta", report)
            self.assertEqual(report["baseline"]["score"]["total"], round(evaluate.load_baseline()["score"]["total"], 2))
            self.assertGreaterEqual(len(report["limitations"]), 3)
            markdown = (folder / "latest.md").read_text(encoding="utf-8")
            for heading in ("# 方块交易所 · 自动评测报告", "## 1. 评分维度对比", "## 4. 局限与复现"):
                self.assertIn(heading, markdown)
            self.assertIn("不是实盘收益预测", markdown)


if __name__ == "__main__":
    unittest.main()
