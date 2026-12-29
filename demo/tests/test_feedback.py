"""离线反馈脚本的端到端自测。"""

import json
import subprocess
import sys
import tempfile
import unittest
import zipfile
from pathlib import Path

SCRIPT = Path(__file__).resolve().parents[1] / "tools" / "summarize-feedback.py"
RUN = "abc123456789abcd"
PLAYER = "p_" + "8" * 24
SECOND = "p_" + "a" * 24
THIRD = "p_" + "b" * 24


class FeedbackTests(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory(dir=Path(__file__).resolve().parent)
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name)

    def pack(self, name, events, side="server", dropped=0, extra=""):
        path = self.root / (name + ".zip")
        rows = []
        for seq, event in enumerate(events, 1):
            head = dict(v=1, at=1735689600, side=side, run=RUN, seq=seq)
            if side == "server" and event.get("kind") not in {"project_lifecycle", "project_hour"}:
                head["player"] = PLAYER
            head.update(event)
            rows.append(json.dumps(head))
        with zipfile.ZipFile(path, "w", zipfile.ZIP_DEFLATED) as archive:
            archive.writestr("manifest.json", json.dumps(dict(
                schema=1, side=side, run=RUN, dropped_this_run=dropped)))
            archive.writestr("events/sample.jsonl", "\n".join(rows) + "\n" + extra)
            archive.writestr("events/../unsafe.jsonl", "bad")
        return path

    def summary(self, *args, status=0):
        result = subprocess.run([sys.executable, "-B", "-X", "utf8", str(SCRIPT), *map(str, args)],
                                capture_output=True, encoding="utf-8", timeout=15)
        self.assertEqual(status, result.returncode, result.stderr)
        for private in [PLAYER, SECOND, THIRD, RUN, "hidden_text"]:
            self.assertNotIn(private, result.stdout + result.stderr)
        self.assertFalse((self.root / "unsafe.jsonl").exists())
        return result.stdout

    def test_raid_report(self):
        a = dict(kind="raid_result", theme="depot", guide="PATROL", outcome="EXTRACTED",
                 party=2, contested=False, earned=125, first_bonus=120, equipped=True,
                 kit_value=270, lost_value=0, carried=1, cargo_value=55, kills=1,
                 stations=0, core=False, ticks=600, credits=125)
        dead = dict(a, outcome="DEAD", player=SECOND, earned=0, first_bonus=0, lost_value=270)
        stop = dict(dead, guide="UNKNOWN", outcome="INTERRUPTED", lost_value=0, ticks=0)
        order = dict(kind="raid_order", action="BUY", delta=-270, credits=0)
        events = [a, dead, stop, order, dict(order, action="EXCHANGE", delta=200, credits=200),
                  dict(order, action="LIQUIDATE", delta=55, credits=55),
                  dict(a, guide="hidden_text"), dict(order, delta=10), dict(stop, lost_value=270)]
        path = self.pack("raid", events)
        text = self.summary(path, path)
        self.assertIn("全部 | 2 | 1 | 1 | 0 | 0 | 1 | 50.0% | 100.0%", text)
        self.assertIn("外围巡检 | 2 | 30.0 | 2 | 0 | 0 | 55", text)
        self.assertIn("其中消耗或遗失标价 270", text)
        self.assertIn("共带回 1 件，按回收报价估值 55", text)
        self.assertIn("行动奖励 125 战备点（含首撤 120），合并交易后净变化 +110 战备点", text)
        self.assertIn("跳过重复 6 条，格式错误 6 条", text)

    def test_raid_encounter_labels(self):
        import re
        import runpy

        allowed = runpy.run_path(str(SCRIPT))["RAID_ROSTER"]
        source = SCRIPT.parents[2] / "code/src/main/java/cn/contribution/raid/RaidThreat.java"
        actual = {}
        for key, theme, title, finisher in re.findall(
                r'\b(\w+)\(\s*(\w+),\s*"([^"]+)",\s*Body\.\w+,\s*Habit\.\w+,'
                r'\s*\d+,\s*\w+,\s*(\w+),\s*Goods\.', source.read_text(encoding="utf8")):
            index = int(finisher == "null")
            actual.setdefault(theme.lower(), ({}, {}))[index][key.lower()] = title
        self.assertEqual(actual, allowed)

    def test_raid_encounter_without_exposing_names(self):
        event = dict(kind="raid_encounter", theme="depot", boss="gantry", west="loader", east="sorter",
                     outcome="EXTRACTED", party=2, contested=False)
        for slot in ("boss", "west", "east"):
            for kind, v in dict(near=True, targets=2, exposed=1, counters=1, down=True).items():
                event[slot + "_" + kind] = v
        rows = [event, dict(event, outcome="DEAD", boss_down=False),
                dict(event, east="hidden_text"), dict(event, west="sorter"),
                dict(event, boss="angler"), dict(event, west_counters=-1),
                dict(event, outcome="INTERRUPTED"), dict(event, east_down="false")]
        text = self.summary(self.pack("encounters", rows))
        self.assertIn("分拣中心 | 首领 | 悬吊蟹 · 千钧 | 2 | 2 | 4 | 2 | 2 | 1 | 50.0%", text)
        self.assertIn("精英 | 装卸班长 | 2 | 2 | 4 | 2 | 2 | 2", text)
        self.assertIn("格式错误 6 条", text)
        self.assertNotIn("行动奖励 ", text)

    def test_raid_field_counts(self):
        old = dict(kind="raid_result", theme="bloom", guide="SURVEY", outcome="EXTRACTED",
                   party=1, contested=False, earned=0, first_bonus=0, equipped=False,
                   kit_value=0, lost_value=0, carried=0, cargo_value=0, kills=0,
                   stations=0, core=False, ticks=14401, credits=500)
        used = dict(old, parts=2, parts_value=95, resumes=1, folds=0, surveyed=3,
                    maneuvers=2, counters=1, ticks=36000, outcome="TIMEOUT")
        idle = dict(used, parts=0, parts_value=0, resumes=0, folds=0, surveyed=0,
                    maneuvers=0, counters=0, ticks=21000, outcome="DEAD")
        events = [old, used, idle, dict(used, outcome="INTERRUPTED"),
                  dict(used, ticks=36001), dict(used, parts=-2), dict(used, parts_value=0)]
        text = self.summary(self.pack("field", events))
        self.assertIn("绯灯古镇 | 3 | 1 | 1 | 0 | 1 | 1 | 33.3%", text)
        self.assertIn("绯灯古镇 | 3 | 1190.0 | 0 | 0 | 0 | 0", text)
        self.assertIn("聚落寻珍 | 2 | 50.0% | 2 | 95 | 1 | 0 | 3 | 50.0% | 2 | 50.0% | 1", text)
        self.assertIn("格式错误 3 条", text)
        self.assertIn("合并交易后净变化 +0 战备点", text)

    def test_economy_and_overlap(self):
        events = [dict(kind="wallet", type="CHECK_IN", delta=20),
                  dict(kind="wallet", type="SHOP_BUY", delta=-8),
                  dict(kind="online_time", seconds=1800, total_seconds=9999),
                  dict(kind="daily_checkin", amount=20),
                  dict(kind="activity_score", industry="contribution:mining_metallurgy", group="bulk",
                       rule="mine/minecraft:stone", raw_points=8, discounted_units=120, paid_units=50,
                       hour_lost_units=50, day_lost_units=20),
                  dict(kind="shop_purchase", product="skin", cosmetic="hidden_text", paid=8, quantity=1),
                  dict(kind="stock_trade", buy=True, gross=101, price=10, fee=0, quantity=10),
                  dict(kind="stock_reject", buy=True, code="frequency"),
                  dict(kind="stock_reject", buy=True, code="unavailable"),
                  dict(kind="company_dividend", budget=5, distributed=4, paid=3, pending=1, recipients=1),
                  dict(kind="loss", count=3)]
        first = self.pack("hidden_text", events[:3], dropped=1)
        later = self.pack("later", events, dropped=4)
        text = self.summary(later, first)
        for fragment in ["2025-01-01 00:00:00", "跳过重复 3 条", "丢弃至少 4 条", "1 名活跃玩家",
                         "| 合计 | 2 | 20 | 8 | 12 |", "0.50 人时", "日常签到 | 1 | 1 | 20",
                         "采矿冶金 | 8 | 2 | 2.5 | 1 | 2.5", "挖掘 · 石头", "武器皮肤 · 未细分",
                         "买入 | 1 | 10 | 101 | 0", "买入 | 1 | 1 | 50.0% | 1", "结算时暂存 1"]:
            self.assertIn(fragment, text)

    def test_dividend_concentration_and_wallet_flow(self):
        def dividend(player, paid, pending=0, company="sky"):
            return dict(kind="stock_dividend", player=player, company=company,
                        stock_id=1 if company == "sky" else 2, epoch_hour=500000,
                        eligible_shares=5, award=paid+pending, paid=paid, pending=pending)

        events = [dict(kind="join"), dividend(PLAYER, 2, 1), dividend(PLAYER, 1, company="rail"),
                  dividend(SECOND, 0, 1), dividend(THIRD, 0),
                  dict(kind="company_dividend", budget=6, distributed=4, paid=2, pending=2, recipients=2),
                  dict(kind="company_dividend", budget=1, distributed=1, paid=1, pending=0, recipients=1),
                  dict(kind="wallet", type="STOCK", flow="STOCK_DIVIDEND", delta=3),
                  dict(kind="wallet", type="STOCK", flow="STOCK_SELL", delta=10),
                  dict(kind="wallet", type="SPEND", flow="STOCK_BUY", delta=-20),
                  dict(kind="wallet", type="REFUND", flow="STOCK_REFUND", delta=6),
                  dict(kind="wallet", type="STOCK", delta=7)]
        path = self.pack("dividends", events)
        text = self.summary(path, path)
        for fragment in ["1 名活跃玩家", "有资格 3 人，实际分得 2 人", "比例为 80.0%",
                         "预算 7，已分配 5，当场到账 3，结算时暂存 2", "| 合计 | 5 | 26 | 20 | 6 |",
                         "| 股票分红 | 1 | 3 |", "| 股票卖出 | 1 | 10 |", "| 股票买入 | 1 | 0 | 20 |",
                         "| 股票退还及领取 | 1 | 6 |", "| 股票 | 1 | 7 |"]:
            self.assertIn(fragment, text)
        zero = self.summary(self.pack("zero", [dividend(SECOND, 0), dict(dividend(PLAYER, 1), award=3)]))
        self.assertIn("格式错误 1 条", zero)
        self.assertIn("有资格 1 人，实际分得 0 人", zero)
        self.assertIn("无分配金额", zero)
        self.assertNotIn("名活跃玩家", zero)

    def test_task_payments_and_activity_receipts(self):
        def task(action, player=PLAYER, goal="stone", reward=11):
            return dict(kind="task", player=player, action=action, goal=goal, reward=reward)

        rows = [task("posted"), task("posted"), task("accepted", SECOND), task("abandoned", SECOND),
                task("accepted", SECOND), task("cancelled"), task("paid", SECOND), task("refunded"),
                task("paid", THIRD, "hidden_text", 5),
                dict(kind="wallet", type="TASK_POST", flow="TASK_POST", delta=-11),
                dict(kind="wallet", type="TASK_POST", delta=-11),
                dict(kind="wallet", type="TASK_FEE", delta=-2),
                dict(kind="wallet", type="TASK_FEE", delta=-2),
                dict(kind="wallet", type="TASK_REFUND", delta=11),
                dict(kind="wallet", type="TASK_REWARD", delta=11, player=SECOND),
                dict(kind="wallet", type="TASK_REWARD", delta=5, player=THIRD),
                dict(kind="ui_present", surface="contribution", mode="vanilla", page="activity"),
                dict(kind="ui_present", surface="contribution", mode="client", page="activity")]
        server = self.pack("tasks", rows)
        client = self.pack("activity", [dict(kind="client_ui_wait", surface="contribution",
                                             to_page="activity", wait_ms=700)], side="client")
        text = self.summary(server, server, client)
        for fragment in ["2 名活跃玩家", "未识别事件 0 条", "## 任务与委托", "| 合计 | 7 | 27 | 26 | 1 |",
                         "| 任务托管 | 2 | 0 | 22 | -22 |", "| 任务手续费 | 2 | 0 | 4 | -4 |",
                         "| 任务退款 | 1 | 11 | 0 | 11 |", "| 任务奖励 | 2 | 16 | 0 | 16 |",
                         "| 挖掘石头 | 2 | 2 | 1 | 1 | 1 | 1 |", "| 未收录任务 | 0 | 0 | 0 | 0 | 1 | 0 |",
                         "个人贡献回执发往原版对话框 1 次，发往专用客户端 1 次", "贡献值 · 个人贡献回执 | 1 | 700.0 | 1"]:
            self.assertIn(fragment, text)
        offline = self.summary(self.pack("offline", [task("paid"), task("refunded"),
            task("hidden_text"), task("posted", reward=4), task("paid", reward=201),
            task("accepted", reward=True)]))
        self.assertIn("格式错误 4 条", offline)
        self.assertNotIn("名活跃玩家", offline)
        self.assertNotIn("| 合计 |", offline)
        self.assertNotIn("## 任务与委托", self.summary(self.pack("old", [dict(kind="join")])))

    def test_escrow_and_income_are_separate(self):
        rows = [dict(kind="wallet", type=t, delta=v, income_delta=income) for t, v, income in (
            ("TASK_POST", -11, 0), ("TASK_FEE", -2, 0), ("TASK_REWARD", 11, 0),
            ("TASK_REWARD", 5, 5), ("AUCTION_BID", -50, 0), ("AUCTION_REFUND", 50, 0),
            ("AUCTION_BID", -51, 0), ("LOTTERY_DRAW", -10, 0))]
        rows.extend(dict(kind="auction", action=k, amount=v, cosmetic="hidden_text")
                    for k, v in (("bid", 50), ("bid", 51), ("outbid", 50), ("won", 51)))
        text = self.summary(self.pack("escrow", rows))
        for expected in ("系统增发 5 点，玩家委托转入 11 点，手续费 2 点", "委托本金托管净增 0 点",
                         "| 合计 | 8 | 66 | 124 | -58 |", "中标金额 51 点", "拍卖托管", "拍卖退款", "商店抽奖"):
            self.assertIn(expected, text)
        only = self.summary(self.pack("older", [
            dict(kind="wallet", type="TASK_REWARD", delta=5),
            dict(kind="wallet", type="TASK_REWARD", delta=5, income_delta=True),
            dict(kind="wallet", type="TASK_REWARD", delta=11, income_delta=5),
            dict(kind="auction", action="won", amount=7)]))
        self.assertIn("未确认的流水净额 21 点", only)
        self.assertNotIn("委托本金托管净增", only)
        self.assertNotIn("名活跃玩家", only)

    def test_project_closes_and_snapshots_are_separate(self):
        def phase(stage, stock, hour, end):
            return dict(kind="project_lifecycle", project="quarry", stock_id=stock,
                        phase=stage, epoch_hour=hour, end_hour=end)

        def quote(stock, hour, points):
            return dict(kind="project_hour", project="quarry", stock_id=stock, epoch_hour=hour,
                        points_24h=points, points_168h=4200, fair=32, price=34, supply=8)

        def redeem(player, shares, gross, fee, paid, pending):
            return dict(kind="project_redemption", player=player, stock_id=77, epoch_hour=480,
                        quantity=shares, supply=8, fair=32, balance=2000, gross=gross,
                        fee=fee, paid=paid, pending=pending)

        # Same project key can have multiple stock IDs. The newest observations arrive first.
        events = [phase("CLOSED", 77, 480, 480), quote(77, 480, 2300),
                  phase("PREVIEW", 0, 0, 24), phase("ACTIVE", 77, 24, 1008),
                  phase("RETIRING", 77, 408, 480), quote(77, 404, 1234), quote(81, 720, 72),
                  dict(kind="company_hour", work_units=80),
                  redeem(PLAYER, 4, 130, 3, 127, 0), redeem(SECOND, 3, 97, 2, 10, 85),
                  redeem(THIRD, 1, 32, 1, 0, 31),
                  dict(kind="wallet", type="REFUND", flow="STOCK_REFUND", delta=127),
                  dict(kind="wallet", player=SECOND, type="REFUND", flow="STOCK_REFUND", delta=10)]
        path = self.pack("projects", events)
        text = self.summary(path, path)
        for fragment in ["未识别事件 0 条", "跳过重复 13 条", "公司结算期间新增业绩 4 分",
                         "预告 1 次，上市 1 次，转为只卖 1 次，已清算 1 次",
                         "最近一次预告为开山营造", "1970-01-02 00:00 UTC", "收到 3 条行情快照",
                         "| 77 | 开山营造 | 已清算 | 1970-01-21 00:00 | 1970-01-21 00:00 | 2300 |",
                         "| 81 | 开山营造 | — | — |", "自动清算涉及 3 人，共 3 笔、8 股",
                         "分摊毛额 259 点，手续费 6 点，当场到账 137 点，新增待领 116 点",
                         "股票退还及领取 | 2 | 137 | 0 | 137 |"]:
            self.assertIn(fragment, text)
        self.assertNotIn("名活跃玩家", text)
        self.assertNotIn("| 卖出 |", text)
        self.assertNotIn("1234", text)

    def test_project_validation_and_old_exports(self):
        old = self.summary(self.pack("old", [dict(kind="company_hour", work_units=200)]))
        self.assertNotIn("## 项目股", old)
        phase = dict(kind="project_lifecycle", project="hidden_text", stock_id=22,
                     phase="ACTIVE", epoch_hour=48, end_hour=96)
        quote = dict(kind="project_hour", project="hidden_text", stock_id=22, epoch_hour=48,
                     points_24h=1, points_168h=10, fair=30, price=30, supply=0)
        broken = dict(kind="project_redemption", stock_id=22, epoch_hour=96, fair=30,
                      quantity=1, supply=1, gross=30, fee=1, paid=30, pending=0, balance=30)
        text = self.summary(self.pack("unknown-project", [
            phase, quote, dict(phase, phase="PREVIEW"), dict(phase, phase="hidden_text"),
            dict(phase, end_hour=10**17), dict(quote, points_168h=0), broken]))
        self.assertIn("格式错误 5 条", text)
        self.assertIn("| 22 | 未收录项目 | 上市 |", text)
        self.assertNotIn("自动清算涉及", text)

    def test_distinct_buyers_and_capped_players(self):
        def score(player, hour, day, group="bulk"):
            return dict(kind="activity_score", player=player, industry="contribution:mining_metallurgy",
                        group=group, rule="mine/minecraft:stone", raw_points=1, discounted_units=20,
                        paid_units=20-hour-day, hour_lost_units=hour, day_lost_units=day)

        def order(player, product, paid):
            return dict(kind="shop_purchase", player=player, product=product, quantity=1,
                        cosmetic="hidden_text", paid=paid)

        text = self.summary(self.pack("participants", [
            score(PLAYER, 20, 0), score(PLAYER, 0, 20), score(SECOND, 0, 20), score(THIRD, 0, 0),
            score(THIRD, 10, 10, "engineering"), order(PLAYER, "skin", 50), order(PLAYER, "vanity", 5),
            order(SECOND, "skin", 20), order(THIRD, "physical", 25)]))
        for fragment in ["商店买家 3 人，订单实付 100 点", "外观买家 2 人，外观实付 75 点",
                         "占商店总消费 75.0%", "武器皮肤 | 2 | 2 | 70 | 2",
                         "| 批量 | 3 | 1 | 2 | 2 | 66.7% |", "| 工程 | 1 | 1 | 1 | 1 | 100.0% |"]:
            self.assertIn(fragment, text)

    def test_performance_wait_and_export(self):
        server = self.pack("server", [
            dict(kind="ui_present", surface="stock", mode="vanilla"),
            dict(kind="performance", elapsed_ms=60000, ticks=1000, tick_us=10000000, max_tick_us=110000,
                 over_50_ms=2, over_100_ms=1, over_250_ms=0, callback_us=100000, max_callback_us=10000,
                 max_online=5, jobs=50, failures=0, rejected=1, wait_us=5000, db_us=10000,
                 max_db_us=4200, max_wait_us=300)])
        client = self.pack("client", [
            dict(kind="client_ui_visit", surface="stock", duration_ms=4000, frames=100, gaps_100ms=1,
                 slow_extracts=1, requests=2, responses=2, longest_gap_ms=150, max_extract_ms=51),
            dict(kind="client_ui_wait", surface="stock", wait_ms=20),
            dict(kind="client_ui_wait", surface="stock", to_page="detail", wait_ms=600)], side="client")
        out = self.root / "report.md"
        self.assertFalse(self.summary(server, client, "--out", out))
        text = out.read_text("utf-8")
        for fragment in ["去重后 5 条", "整刻 | 1000 | 10.000 | 110.000", "股票 | 1 | 0",
                         "股票 | 1 | 4.00 | 100", "股票 | 2 | 310.0 | 600 | 600", "股票 · 详情 | 1 | 600.0 | 1"]:
            self.assertIn(fragment, text)
        self.summary(server, "--out", server, status=2)
        self.assertTrue(zipfile.is_zipfile(server))

    def test_invalid_input_and_limits(self):
        path = self.pack("hidden_text", [dict(kind="wallet", delta=True, type="hidden_text"),
                                         dict(kind="hidden_text")],
                         extra="invalid\n" + "x" * 18000 + "\n")
        text = self.summary(path, self.root / "missing.zip")
        self.assertIn("异常包 1", text)
        self.assertIn("格式错误 3 条", text)
        self.assertIn("未识别事件 1 条", text)
        self.assertIn("客户端等待无样本", text)
        self.summary(*([path] * 33), status=2)


if __name__ == "__main__":
    unittest.main()
