"""玩家盘（真人 PvP）规则引擎测试：不启动 HTTP 服务。"""
from __future__ import annotations

import math
import random
import sys
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
if str(ROOT) not in sys.path:
    sys.path.insert(0, str(ROOT))

from pvp_engine import (  # noqa: E402
    ARENA_MIN_STAKE,
    DAILY_LIMIT,
    MAX_PLAYERS,
    MIN_PLAYERS_AUTO_CLOSE,
    START_BALANCE,
    SYSTEM_FEE_RATE,
    Game,
    GameError,
)


def fee(gross: int) -> int:
    return math.ceil(gross * SYSTEM_FEE_RATE)


class PvpEngineTests(unittest.TestCase):
    def assertGameError(self, code: str, callable_, *args, **kwargs) -> None:
        with self.assertRaises(GameError) as ctx:
            callable_(*args, **kwargs)
        self.assertEqual(ctx.exception.code, code)

    def test_01_room_limits_names_and_auth(self) -> None:
        game = Game(seed=20260601)
        host = game.add_player("阿明", host=True)
        self.assertTrue(host.host)
        game.add_player("小红")
        game.add_player("小刚")
        game.add_player("小美")
        game.add_player("小杰")
        self.assertEqual(len(game.players), MAX_PLAYERS)
        self.assertGameError("ROOM_FULL", game.add_player, "第六人")

        other = Game(seed=20260601)
        other.add_player("甲", host=True)
        other.add_player(" 小明 ")
        with self.assertRaises(GameError) as ctx:
            other.add_player("小明")
        self.assertEqual(ctx.exception.code, "NAME_TAKEN")
        self.assertGameError("BAD_NAME", other.add_player, "   ")
        self.assertGameError("BAD_NAME", other.add_player, "x" * 13)
        self.assertGameError("BAD_NAME", other.add_player, "换\x01行")
        self.assertGameError("UNAUTHORIZED", other.authenticate, host.id, "wrong-token")
        self.assertGameError("UNAUTHORIZED", other.authenticate, "p99", host.token)

    def test_02_arena_zero_sum_refund_and_validation(self) -> None:
        game = Game(seed=20260601)
        a = game.add_player("阿明", host=True)
        b = game.add_player("小红")
        self.assertGameError("BAD_INPUT", game.set_arena, a.id, "sideways", 10)
        self.assertGameError("BAD_INPUT", game.set_arena, a.id, "up", ARENA_MIN_STAKE - 1)
        self.assertGameError("INSUFFICIENT_CASH", game.set_arena, a.id, "up", START_BALANCE + 1)

        game.set_arena(a.id, "up", 100)
        game.set_arena(a.id, "down", 60)  # 更新同一张擂台票，不重复冻结
        va = game.view_for(a.id)
        self.assertEqual(va["me"]["cash"], START_BALANCE - 60)
        self.assertEqual(va["me"]["frozen"]["arena"], 60)
        self.assertEqual(va["me"]["arena"]["stake"], 60)
        game.set_arena(a.id, "up", 100)  # 改回本用例的看涨 100
        game.set_arena(b.id, "down", 50)
        vb = game.view_for(b.id)
        self.assertEqual(vb["me"]["cash"], START_BALANCE - 50)
        self.assertEqual(vb["arenaPool"]["up"], 100)
        self.assertEqual(vb["arenaPool"]["down"], 50)

        featured = game.featured_ticker()
        open_price = game.stocks[featured]["price"]
        trigger = game.set_ready(a.id, True)
        self.assertFalse(trigger)
        self.assertTrue(game.set_ready(b.id, True))
        self.assertEqual(game.day, 2)
        va = game.view_for(a.id)
        vb = game.view_for(b.id)
        report = va["lastReport"]
        arena = report["arena"]
        close_price = arena["closePrice"]
        self.assertEqual(close_price, report["closes"][featured]["closePrice"])
        self.assertEqual(arena["pool"], 150)
        expected_outcome = "up" if close_price > open_price else "down" if close_price < open_price else "tie"
        self.assertEqual(arena["outcome"], expected_outcome)
        if expected_outcome == "up":
            self.assertEqual(va["me"]["cash"], START_BALANCE + 50)
            self.assertEqual(vb["me"]["cash"], START_BALANCE - 50)
            self.assertEqual(arena["winners"][0]["playerId"], a.id)
            self.assertEqual(arena["losers"][0]["playerId"], b.id)
        else:
            self.assertEqual(vb["me"]["cash"], START_BALANCE + 50)
            self.assertEqual(va["me"]["cash"], START_BALANCE - 50)
            self.assertEqual(arena["winners"][0]["playerId"], b.id)
        self.assertEqual(va["me"]["cash"] + vb["me"]["cash"], 2 * START_BALANCE)
        self.assertEqual(va["me"]["frozen"]["total"], 0)
        self.assertEqual(vb["me"]["frozen"]["total"], 0)

        # 单边下注：只有 A 下注，收盘全额退回，不产生输赢
        cash_before = va["me"]["cash"]
        arena_before = va["me"]["arenaNet"]
        game.set_arena(a.id, "up", 300)
        game.force_close(a.id)
        va = game.view_for(a.id)
        arena2 = va["lastReport"]["arena"]
        self.assertTrue(arena2["refunded"])
        self.assertEqual(arena2["winners"], [])
        self.assertEqual(len(arena2["refunds"]), 1)
        self.assertEqual(arena2["refunds"][0]["playerId"], a.id)
        self.assertEqual(va["me"]["cash"], cash_before)
        self.assertEqual(va["me"]["arenaNet"], arena_before)
        self.assertEqual(va["me"]["frozen"]["arena"], 0)

    def test_03_peer_matching_price_time_priority_and_midpoint(self) -> None:
        game = Game(seed=20260601)
        a = game.add_player("买方甲", host=True)
        b = game.add_player("卖方乙")
        c = game.add_player("卖方丙")
        # 第 1 日：乙、丙各自通过系统盘买入 10 股 REDS 以便第 2 日有股可卖
        game.place_system_order(b.id, "buy", "REDS", 10)
        game.place_system_order(c.id, "buy", "REDS", 10)
        for p in (a, b, c):
            game.set_ready(p.id, True)
        self.assertEqual(game.day, 2)
        cash_b = game.view_for(b.id)["me"]["cash"]
        cash_c = game.view_for(c.id)["me"]["cash"]

        # 第 2 日：甲买 5@100；乙先挂卖 4@94；丙后挂卖 4@94
        game.place_peer_order(a.id, "buy", "REDS", 5, 100)
        self.assertEqual(game.view_for(a.id)["me"]["reservedCash"], 500)
        game.place_peer_order(b.id, "sell", "REDS", 4, 94)
        game.place_peer_order(c.id, "sell", "REDS", 4, 94)
        # 股权在挂单期间被冻结，可卖数量下降
        self.assertEqual(game.view_for(b.id)["me"]["holdings"][0]["availableQty"], 6)
        open_orders = game.view_for(a.id)["openPeerOrders"]
        self.assertEqual(len(open_orders), 3)
        self.assertEqual([o["name"] for o in open_orders if o["side"] == "sell"], ["卖方乙", "卖方丙"])

        for p in (a, b, c):
            game.set_ready(p.id, True)
        self.assertEqual(game.day, 3)
        va = game.view_for(a.id)
        vb = game.view_for(b.id)
        vc = game.view_for(c.id)
        report = va["lastReport"]
        trades = report["peerTrades"]
        self.assertEqual(len(trades), 2)  # 甲买 5 股：先成交乙 4 股，再成交丙 1 股
        first, second = trades
        self.assertEqual(first["qty"], 4)
        self.assertEqual(first["price"], (100 + 94) // 2)
        self.assertEqual(first["buyerId"], a.id)
        self.assertEqual(first["sellerId"], b.id)
        self.assertEqual(second["qty"], 1)
        self.assertEqual(second["price"], (100 + 94) // 2)
        self.assertEqual(second["buyerId"], a.id)
        self.assertEqual(second["sellerId"], c.id)
        self.assertEqual(report["peerExpired"], 1)  # 丙的同价后手卖单剩 3 股未成交

        self.assertEqual(va["me"]["cash"], START_BALANCE - 5 * 97)
        self.assertEqual(va["me"]["reservedCash"], 0)
        self.assertEqual(va["me"]["frozen"]["total"], 0)
        self.assertEqual(len(va["me"]["holdings"]), 1)
        holding_a = va["me"]["holdings"][0]
        self.assertEqual(holding_a["ticker"], "REDS")
        self.assertEqual(holding_a["qty"], 5)
        self.assertEqual(holding_a["availableQty"], 5)
        self.assertEqual(holding_a["cost"], 5 * 97)
        self.assertAlmostEqual(holding_a["avgCost"], 97.0)
        self.assertEqual(va["me"]["peerTrades"], 2)  # 买方逐笔成交计数：乙 4 股 + 丙 1 股

        self.assertEqual(vb["me"]["cash"], cash_b + 4 * 97)
        self.assertEqual(vb["me"]["peerTrades"], 1)
        holding_b = vb["me"]["holdings"][0]
        self.assertEqual(holding_b["qty"], 6)
        self.assertEqual(holding_b["availableQty"], 6)

        self.assertEqual(vc["me"]["cash"], cash_c + 97)
        self.assertEqual(vc["me"]["peerTrades"], 1)
        holding_c = vc["me"]["holdings"][0]
        self.assertEqual(holding_c["qty"], 9)
        self.assertEqual(holding_c["availableQty"], 9)
        self.assertEqual(vc["me"]["reservedCash"], 0)
        self.assertEqual(vc["openPeerOrders"], [])
        # 玩家盘是零和转移：三人的玩家盘成交合计为 0（不计系统盘历史）
        self.assertEqual((va["me"]["cash"] - START_BALANCE) + (vb["me"]["cash"] - cash_b) + (vc["me"]["cash"] - cash_c), 0)

    def test_04_peer_no_cross_validation_and_ready_lock(self) -> None:
        game = Game(seed=20260601)
        a = game.add_player("甲", host=True)
        b = game.add_player("乙")
        # 无持仓不能裸卖空（玩家盘或系统盘都不行）
        self.assertGameError("INSUFFICIENT_SHARES", game.place_peer_order, a.id, "sell", "REDS", 1, 100)
        self.assertGameError("INSUFFICIENT_SHARES", game.place_system_order, a.id, "sell", "REDS", 1)
        self.assertGameError("BAD_INPUT", game.place_peer_order, a.id, "buy", "REDS", 0, 100)
        self.assertGameError("BAD_INPUT", game.place_peer_order, a.id, "buy", "REDS", 1, 0)
        self.assertGameError("BAD_INPUT", game.place_peer_order, a.id, "buy", "REDS", 1, 10000)
        self.assertGameError("BAD_TICKER", game.place_peer_order, a.id, "buy", "NOPE", 1, 100)
        self.assertGameError("BAD_INPUT", game.place_system_order, a.id, "buy", "REDS", -1)
        self.assertGameError("BAD_INPUT", game.set_ready, a.id, "yes")

        # 先让两人各有 5 股 REDS
        game.place_system_order(a.id, "buy", "REDS", 5)
        game.place_system_order(b.id, "buy", "REDS", 5)
        game.set_ready(a.id, True)
        game.set_ready(b.id, True)
        self.assertEqual(game.day, 2)
        self.assertEqual(game.view_for(a.id)["me"]["holdings"][0]["qty"], 5)
        self.assertEqual(game.view_for(b.id)["me"]["holdings"][0]["qty"], 5)
        cash_a = game.view_for(a.id)["me"]["cash"]
        cash_b = game.view_for(b.id)["me"]["cash"]

        # 同一天只能有一张玩家盘单；先撤再挂
        game.place_peer_order(a.id, "sell", "REDS", 5, 110)
        self.assertGameError("ORDER_EXISTS", game.place_peer_order, a.id, "sell", "REDS", 5, 105)
        game.clear_peer_order(a.id)
        self.assertEqual(game.view_for(a.id)["me"]["reservedCash"], 0)
        self.assertEqual(game.view_for(a.id)["me"]["holdings"][0]["availableQty"], 5)
        game.place_peer_order(a.id, "sell", "REDS", 5, 110)
        game.place_peer_order(b.id, "buy", "REDS", 5, 100)

        # 准备后锁定
        game.set_ready(a.id, True)
        self.assertGameError("READY_LOCKED", game.clear_peer_order, a.id)
        self.assertGameError("READY_LOCKED", game.set_arena, a.id, "up", 10)
        game.set_ready(a.id, False)
        self.assertEqual(game.view_for(a.id)["me"]["peerOrder"]["price"], 110)

        game.set_ready(a.id, True)
        game.set_ready(b.id, True)
        self.assertEqual(game.day, 3)
        report = game.view_for(a.id)["lastReport"]
        self.assertEqual(report["peerTrades"], [])
        self.assertEqual(report["peerExpired"], 2)
        va = game.view_for(a.id)
        vb = game.view_for(b.id)
        self.assertEqual(va["me"]["holdings"][0]["qty"], 5)
        self.assertEqual(va["me"]["holdings"][0]["availableQty"], 5)
        self.assertEqual(vb["me"]["holdings"][0]["qty"], 5)
        self.assertEqual(vb["me"]["holdings"][0]["availableQty"], 5)
        self.assertEqual(va["me"]["reservedCash"], 0)
        self.assertEqual(vb["me"]["reservedCash"], 0)
        self.assertEqual(va["me"]["cash"], cash_a)  # 未成交，资金回到当日开始前
        self.assertEqual(vb["me"]["cash"], cash_b)
        self.assertEqual(va["openPeerOrders"], [])

    def test_05_system_desk_fee_reserve_refund_and_sell(self) -> None:
        game = Game(seed=20260601)
        a = game.add_player("甲", host=True)
        b = game.add_player("乙")
        prev_price = game.stocks["REDS"]["price"]
        game.place_system_order(a.id, "buy", "REDS", 10)
        self.assertGameError("ORDER_EXISTS", game.place_system_order, a.id, "buy", "REDS", 1)
        worst = math.ceil(prev_price * (1 + DAILY_LIMIT))
        worst_gross = 10 * worst
        expected_reserve = worst_gross + fee(worst_gross)
        va = game.view_for(a.id)
        self.assertEqual(va["me"]["reservedCash"], expected_reserve)
        self.assertEqual(va["me"]["cash"], START_BALANCE - expected_reserve)
        self.assertEqual(va["me"]["frozen"]["system"], expected_reserve)

        game.set_ready(a.id, True)
        game.set_ready(b.id, True)
        self.assertEqual(game.day, 2)
        va = game.view_for(a.id)
        report = va["lastReport"]
        fill = report["systemFills"][0]
        close_price = report["closes"]["REDS"]["closePrice"]
        gross = close_price * 10
        fee_paid = fee(gross)
        self.assertEqual(fill["price"], close_price)
        self.assertEqual(fill["fee"], fee_paid)
        self.assertEqual(fill["gross"], gross)
        self.assertEqual(fill["refund"], expected_reserve - gross - fee_paid)
        self.assertEqual(va["me"]["cash"], START_BALANCE - gross - fee_paid)
        self.assertEqual(va["me"]["reservedCash"], 0)
        self.assertEqual(va["me"]["systemTrades"], 1)
        holding = va["me"]["holdings"][0]
        self.assertEqual(holding["ticker"], "REDS")
        self.assertEqual(holding["qty"], 10)
        self.assertEqual(holding["cost"], gross + fee_paid)
        self.assertAlmostEqual(holding["avgCost"], (gross + fee_paid) / 10)
        # 系统盘是 PvE，对手方是系统，另一真人没有因这笔单产生股份或现金变化
        vb = game.view_for(b.id)
        self.assertEqual(vb["me"]["cash"], START_BALANCE)
        self.assertEqual(vb["me"]["holdings"], [])

        # 第 2 日系统盘卖出 5 股
        cash_before = va["me"]["cash"]
        game.place_system_order(a.id, "sell", "REDS", 5)
        self.assertEqual(game.view_for(a.id)["me"]["holdings"][0]["availableQty"], 5)
        game.force_close(a.id)
        va = game.view_for(a.id)
        fill2 = va["lastReport"]["systemFills"][0]
        close2 = va["lastReport"]["closes"]["REDS"]["closePrice"]
        fee2 = fee(close2 * 5)
        self.assertEqual(fill2["side"], "sell")
        self.assertEqual(fill2["qty"], 5)
        self.assertEqual(fill2["price"], close2)
        self.assertEqual(fill2["fee"], fee2)
        self.assertEqual(va["me"]["cash"], cash_before + close2 * 5 - fee2)
        self.assertEqual(va["me"]["holdings"][0]["qty"], 5)
        self.assertEqual(va["me"]["holdings"][0]["availableQty"], 5)
        self.assertEqual(va["me"]["systemTrades"], 2)
        self.assertEqual(va["me"]["frozen"]["total"], 0)

    def test_06_ready_auto_close_only_with_two_players(self) -> None:
        game = Game(seed=20260601)
        a = game.add_player("甲", host=True)
        b = game.add_player("乙")
        self.assertFalse(game.set_ready(a.id, True))
        self.assertEqual(game.day, 1)
        self.assertTrue(game.view_for(a.id)["me"]["ready"])
        self.assertGameError("READY_LOCKED", game.set_arena, a.id, "up", 10)
        self.assertFalse(game.set_ready(a.id, False))
        self.assertEqual(game.day, 1)
        self.assertFalse(game.view_for(a.id)["me"]["ready"])
        game.set_arena(a.id, "up", 10)
        self.assertFalse(game.set_ready(a.id, True))
        self.assertEqual(game.day, 1)  # 只有 A 准备：不触发
        self.assertTrue(game.set_ready(b.id, True))
        self.assertEqual(game.day, 2)
        self.assertEqual(game.view_for(a.id)["lastReport"]["reason"], "all_ready")
        self.assertEqual(game.view_for(a.id)["lastReport"]["closedBy"], "系统")
        self.assertFalse(game.view_for(a.id)["me"]["ready"])
        self.assertFalse(game.view_for(b.id)["me"]["ready"])
        self.assertEqual(game.view_for(a.id)["me"]["frozen"]["total"], 0)

        # 第 2 日：第三位真人中途加入，不准备就不会触发
        c = game.add_player("丙")
        vc = game.view_for(c.id)
        self.assertEqual(vc["day"], 2)
        self.assertEqual(vc["me"]["cash"], START_BALANCE)
        self.assertFalse(game.set_ready(a.id, True))
        self.assertFalse(game.set_ready(b.id, True))
        self.assertEqual(game.day, 2)
        self.assertTrue(game.set_ready(c.id, True))
        self.assertEqual(game.day, 3)
        self.assertEqual(len(game.view_for(c.id)["players"]), 3)
        self.assertEqual(MIN_PLAYERS_AUTO_CLOSE, 2)

    def test_07_force_close_permissions_reset_and_handoff(self) -> None:
        game = Game(seed=20260601)
        a = game.add_player("甲", host=True)
        b = game.add_player("乙")
        game.place_system_order(a.id, "buy", "REDS", 1)
        self.assertGameError("FORBIDDEN", game.force_close, b.id)
        self.assertGameError("FORBIDDEN", game.reset, b.id)
        game.force_close(a.id)
        self.assertEqual(game.day, 2)
        report = game.view_for(a.id)["lastReport"]
        self.assertEqual(report["reason"], "host_force")
        self.assertEqual(report["closedBy"], "甲")
        self.assertEqual(game.view_for(a.id)["me"]["cash"] < START_BALANCE, True)

        game.reset(a.id, seed=123)
        self.assertEqual(game.day, 1)
        va = game.view_for(a.id)
        vb = game.view_for(b.id)
        self.assertIsNone(va["lastReport"])
        self.assertEqual(va["me"]["cash"], START_BALANCE)
        self.assertEqual(vb["me"]["cash"], START_BALANCE)
        self.assertEqual(va["me"]["holdings"], [])
        self.assertEqual(va["me"]["arenaNet"], 0)
        self.assertEqual(len(va["players"]), 2)
        self.assertTrue(va["me"]["isHost"])

        # 房主离开时把主持权交给下一位真人；非房主调用不改变
        game.handoff_host(b.id)
        self.assertTrue(game.view_for(a.id)["me"]["isHost"])
        game.handoff_host(a.id)
        self.assertFalse(game.view_for(a.id)["me"]["isHost"])
        self.assertTrue(game.view_for(b.id)["me"]["isHost"])
        game.force_close(b.id)
        self.assertEqual(game.day, 2)
        self.assertGameError("FORBIDDEN", game.force_close, a.id)

    def test_08_long_run_invariants_with_five_players(self) -> None:
        game = Game(seed=20260601)
        players = [game.add_player(name, host=(index == 0)) for index, name in enumerate(["甲", "乙", "丙", "丁", "戊"])]
        rng = random.Random(20261218)
        tickers = [s["ticker"] for s in game.stocks.values()]
        total_peer_trades = 0
        total_arena_wins = 0
        for round_index in range(35):
            for player in players:
                view = game.view_for(player.id)
                me = view["me"]
                if rng.random() < 0.6:
                    stake = rng.choice([10, 25, 50, 100, 200])
                    if me["cash"] >= stake:
                        game.set_arena(player.id, rng.choice(["up", "down"]), stake)
                # 系统盘：偏向买入，偶尔卖出已有持仓
                if rng.random() < 0.35:
                    if me["cash"] > 2000:
                        game.place_system_order(player.id, "buy", rng.choice(tickers), rng.randint(1, 3))
                elif me["holdings"]:
                    owned = [h for h in me["holdings"] if h["availableQty"] > 0]
                    if owned:
                        pick = rng.choice(owned)
                        game.place_system_order(player.id, "sell", pick["ticker"], rng.randint(1, pick["availableQty"]))
                # 玩家盘：尝试挂一张可能与房友交叉的单；资金/股份不足则忽略
                view = game.view_for(player.id)
                me = view["me"]
                ticker = rng.choice(tickers)
                if rng.random() < 0.45:
                    qty = rng.randint(1, 4)
                    price = rng.choice([60, 80, 100, 120, 150, 180, 220])
                    if me["cash"] >= qty * price:
                        try:
                            side = "sell" if me["holdings"] and rng.random() < 0.3 else "buy"
                            if side == "sell":
                                owned = [h for h in me["holdings"] if h["availableQty"] > 0]
                                if owned:
                                    pick = rng.choice(owned)
                                    game.place_peer_order(player.id, "sell", pick["ticker"], rng.randint(1, pick["availableQty"]), price)
                            else:
                                game.place_peer_order(player.id, "buy", ticker, qty, price)
                        except GameError as exc:
                            if exc.code not in ("INSUFFICIENT_SHARES", "INSUFFICIENT_CASH"):
                                raise
            # 让当日还没挂玩家盘单的两人形成一笔确定交叉，保证长期随机流程也覆盖真人撮合
            free_view = {player.id: game.view_for(player.id)["me"] for player in players}
            seller = next(
                (p for p in players if free_view[p.id]["peerOrder"] is None and any(h["availableQty"] > 0 for h in free_view[p.id]["holdings"])),
                None,
            )
            buyer = next(
                (p for p in players if p is not seller and free_view[p.id]["peerOrder"] is None and free_view[p.id]["cash"] >= 300),
                None,
            )
            if seller is not None and buyer is not None:
                owned = next(h for h in free_view[seller.id]["holdings"] if h["availableQty"] > 0)
                game.place_peer_order(seller.id, "sell", owned["ticker"], 1, 100)
                game.place_peer_order(buyer.id, "buy", owned["ticker"], 1, 300)
            # 用宿主立即收盘推进，避免准备循环中途跨日后误把下一天设为准备
            game.force_close(players[0].id)
            self.assertEqual(game.day, round_index + 2)
            report = game.view_for(players[0].id)["lastReport"]
            self.assertEqual(report["seq"], round_index + 1)
            total_peer_trades += len(report["peerTrades"])
            total_arena_wins += sum(len(a["winners"]) for a in [report["arena"]])
            for player in players:
                view = game.view_for(player.id)
                me = view["me"]
                self.assertGreaterEqual(me["cash"], 0)
                self.assertGreaterEqual(me["reservedCash"], 0)
                self.assertEqual(me["frozen"]["total"], me["reservedCash"])
                self.assertGreaterEqual(me["equity"], 0)
                self.assertEqual(me["peerOrder"], None)
                self.assertEqual(me["systemOrder"], None)
                self.assertEqual(me["arena"], None)
                self.assertFalse(me["ready"])
                for holding in me["holdings"]:
                    self.assertGreaterEqual(holding["qty"], 0)
                    self.assertGreaterEqual(holding["availableQty"], 0)
                    self.assertLessEqual(holding["availableQty"], holding["qty"])
                self.assertEqual(me["cash"] + me["reservedCash"] + me["holdingsValue"], me["equity"])
        self.assertGreater(total_peer_trades, 0)  # 35 日随机流程里确实发生过真人撮合
        self.assertGreater(total_arena_wins, 0)

    def test_09_leave_releases_seat_hands_off_host_and_may_auto_close(self) -> None:
        game = Game(seed=20260601)
        a = game.add_player("甲", host=True)
        b = game.add_player("乙")
        c = game.add_player("丙")
        # 甲有当日三类操作；只有乙、丙准备时，三人房不会自动收盘
        game.set_arena(a.id, "up", 100)
        game.place_peer_order(a.id, "buy", "ANVL", 1, 100)
        game.place_system_order(a.id, "buy", "REDS", 1)
        self.assertGreater(game.view_for(a.id)["me"]["frozen"]["total"], 0)
        self.assertFalse(game.set_ready(b.id, True))
        self.assertFalse(game.set_ready(c.id, True))
        self.assertEqual(game.day, 1)

        # 房主甲离开：乙、丙原本都已准备且剩余真人仍 ≥2，自动收盘进入 D2
        self.assertTrue(game.leave(a.id))
        self.assertEqual(game.day, 2)
        vb = game.view_for(b.id)
        self.assertTrue(vb["me"]["isHost"])
        self.assertFalse(vb["me"]["ready"])
        self.assertEqual(vb["lastReport"]["reason"], "all_ready")
        self.assertEqual(len(vb["players"]), 2)
        self.assertEqual(vb["day"], 2)
        with self.assertRaises(GameError) as ctx:
            game.view_for(a.id)
        self.assertEqual(ctx.exception.code, "PLAYER_NOT_FOUND")

        # 乙离开：只剩丙，不触发自动收盘；丙接任房主
        self.assertFalse(game.leave(b.id))
        self.assertEqual(game.day, 2)
        vc = game.view_for(c.id)
        self.assertTrue(vc["me"]["isHost"])
        self.assertEqual(len(vc["players"]), 1)
        self.assertEqual(vc["me"]["frozen"]["total"], 0)

        # 普通成员带三类订单离开：订单被撤、冻结释放，不影响剩余玩家
        game.set_arena(c.id, "up", 100)
        game.place_peer_order(c.id, "buy", "ANVL", 1, 100)
        game.place_system_order(c.id, "buy", "REDS", 1)
        self.assertGreater(game.view_for(c.id)["me"]["frozen"]["total"], 0)
        d = game.add_player("丁")
        self.assertFalse(game.leave(c.id))
        self.assertTrue(game.view_for(d.id)["me"]["isHost"])
        self.assertEqual(len(game.players), 1)
        # 最后一位离开后房间游戏对象清空
        self.assertFalse(game.leave(d.id))
        self.assertEqual(game.players, {})

    def test_10_simulated_fill_toggle_permissions_and_auth(self) -> None:
        game = Game(seed=20260601)
        host = game.add_player("调试员", host=True)
        guest = game.add_player("房友")
        result = game.configure_simulated(host.id, True)
        self.assertEqual(result, {"enabled": True, "added": 3, "removed": 0, "simulatedCount": 3})
        self.assertEqual(len(game.players), MAX_PLAYERS)
        self.assertEqual(len(game.simulated_players()), 3)
        self.assertEqual(len(game.human_players()), 2)
        self.assertEqual(game.configure_simulated(host.id, True)["added"], 0)

        view = game.view_for(host.id)
        self.assertEqual(view["simulatedCount"], 3)
        self.assertEqual(view["humanCount"], 2)
        self.assertFalse(view["me"]["isSimulated"])
        self.assertEqual(view["me"]["style"], "")
        bots = [player for player in view["players"] if player["isSimulated"]]
        self.assertEqual(len(bots), 3)
        self.assertTrue(all(player["ready"] for player in bots))
        self.assertTrue(all(player["style"] for player in bots))
        self.assertTrue(any(player["isSimulated"] for player in game.view_for(guest.id)["players"]))

        self.assertGameError("FORBIDDEN", game.configure_simulated, guest.id, False)
        self.assertGameError("BAD_INPUT", game.configure_simulated, host.id, "yes")
        self.assertGameError("BAD_INPUT", game.configure_simulated, host.id, 1)
        bot = game.simulated_players()[0]
        self.assertGameError("UNAUTHORIZED", game.authenticate, bot.id, "")
        self.assertGameError("UNAUTHORIZED", game.authenticate, bot.id, bot.token)

        self.assertFalse(game.set_ready(host.id, True))
        self.assertGameError("READY_LOCKED", game.configure_simulated, host.id, False)
        self.assertFalse(game.set_ready(host.id, False))
        removed = game.configure_simulated(host.id, False)
        self.assertEqual(removed, {"enabled": False, "added": 0, "removed": 3, "simulatedCount": 0})
        self.assertEqual(len(game.players), 2)
        self.assertEqual(len(game.simulated_players()), 0)
        self.assertEqual(len(game.human_players()), 2)

    def test_11_simulated_players_drive_all_three_markets(self) -> None:
        game = Game(seed=20260601)
        host = game.add_player("调试员", host=True)
        game.configure_simulated(host.id, True)
        day_one = game.view_for(host.id)
        self.assertTrue(day_one["openPeerOrders"])
        self.assertTrue(all(order["isSimulated"] for order in day_one["openPeerOrders"]))
        self.assertEqual(len({order["ticker"] for order in day_one["openPeerOrders"]}), 1)

        game.close_day(host.id)
        after_one = game.view_for(host.id)
        report = after_one["lastReport"]
        self.assertEqual(report["day"], 1)
        # 擂台：多空两边都有模拟玩家，奖池与输赢都是模拟玩家自己的贡献值
        self.assertGreater(report["arena"]["pool"], 0)
        self.assertGreaterEqual(len(report["arena"]["winners"]), 1)
        self.assertGreaterEqual(len(report["arena"]["losers"]), 1)
        self.assertTrue(all(item["simulated"] for item in report["arena"]["winners"] + report["arena"]["losers"]))
        self.assertTrue(all(item["simulated"] for item in report["arena"]["refunds"]))
        # 系统盘：模拟玩家按 0.6% 手续费向系统买入擂台股
        self.assertTrue(report["systemFills"])
        self.assertTrue(all(fill["simulated"] for fill in report["systemFills"]))
        self.assertTrue(all(math.ceil(fill["gross"] * SYSTEM_FEE_RATE) == fill["fee"] for fill in report["systemFills"]))

        # 次日玩家盘：模拟卖方低 1、买方高 1–2，产生零手续费、模拟玩家之间的撮合成交
        day_two = game.view_for(host.id)
        sides = {order["side"] for order in day_two["openPeerOrders"]}
        self.assertEqual(sides, {"buy", "sell"})
        game.close_day(host.id)
        after_two = game.view_for(host.id)
        peer_trades = after_two["lastReport"]["peerTrades"]
        self.assertGreaterEqual(len(peer_trades), 1)
        for trade in peer_trades:
            self.assertEqual(trade["fee"], 0)
            self.assertTrue(trade["buyerSimulated"] and trade["sellerSimulated"])
            self.assertNotEqual(trade["buyerId"], trade["sellerId"])
            self.assertIn(trade["price"], (108, 109, 110))
        # 房主不做任何操作，不参与模拟陪练之间的分配，资产始终是期初值
        self.assertEqual(after_two["me"]["cash"], START_BALANCE)
        self.assertEqual(after_two["me"]["equity"], START_BALANCE)

    def test_12_simulated_seats_yield_to_humans_and_cleanup_with_host(self) -> None:
        game = Game(seed=20260601)
        host = game.add_player("甲", host=True)
        game.add_player("乙")
        game.configure_simulated(host.id, True)
        bots_before = {bot.id for bot in game.simulated_players()}
        self.assertEqual(len(game.players), MAX_PLAYERS)

        # 满座时真人加入：自动顶掉一个模拟位，但不影响其他真人
        late = game.add_player("丙")
        self.assertEqual(len(game.players), MAX_PLAYERS)
        self.assertEqual(len(game.human_players()), 3)
        self.assertEqual(len(game.simulated_players()), 2)
        bots_after = {bot.id for bot in game.simulated_players()}
        self.assertEqual(len(bots_after), 2)
        self.assertTrue(bots_after < bots_before)
        self.assertEqual(len(game.view_for(host.id)["players"]), MAX_PLAYERS)
        self.assertTrue(any(player["id"] == late.id for player in game.view_for(host.id)["players"]))

        # 房主乙接任时跳过模拟位；模拟玩家不能当房主
        self.assertFalse(game.leave(host.id))
        self.assertTrue(game.view_for("p2")["me"]["isHost"])
        self.assertFalse(any(player.host for player in game.simulated_players()))

        # 关闭模拟：只移除模拟位，剩余真人不受影响，订单正常释放
        game.place_system_order("p2", "buy", "REDS", 1)
        game.configure_simulated("p2", False)
        self.assertEqual(len(game.players), 2)
        self.assertTrue(all(not player.simulated for player in game.players.values()))
        # 最后一位真人离开即删除整个房间（不可能留下纯模拟房）
        self.assertFalse(game.leave("p2"))
        self.assertEqual(len(game.players), 1)
        self.assertFalse(game.leave(late.id))
        self.assertEqual(game.players, {})
        self.assertFalse(game.has_human_players())

    def test_13_many_simulated_days_keep_invariants(self) -> None:
        game = Game(seed=20260601)
        host = game.add_player("调试员", host=True)
        game.configure_simulated(host.id, True)
        peer_days = 0
        for _ in range(24):
            game.close_day(host.id)
            view = game.view_for(host.id)
            report = view["lastReport"]
            if report["peerTrades"]:
                peer_days += 1
            self.assertGreater(report["arena"]["pool"], 0)
            self.assertGreaterEqual(len(report["arena"]["winners"]), 1)
            for player in view["players"]:
                self.assertGreaterEqual(player["equity"], 0)
                for qty in player["positions"].values():
                    self.assertGreaterEqual(qty, 0)
            me = view["me"]
            self.assertGreaterEqual(me["cash"], 0)
            self.assertGreaterEqual(me["frozen"]["total"], 0)
            for position in me["holdings"]:
                self.assertGreaterEqual(position["qty"], 0)
            for trade in report["peerTrades"]:
                self.assertEqual(trade["fee"], 0)
                self.assertNotEqual(trade["buyerId"], trade["sellerId"])
        self.assertEqual(game.day, 25)
        self.assertGreaterEqual(peer_days, 15)
        self.assertEqual(game.view_for(host.id)["me"]["equity"], START_BALANCE)
        self.assertEqual(len(game.players), MAX_PLAYERS)
        self.assertTrue(game.has_human_players())

    def test_14_single_human_with_ready_simulated_does_not_auto_close(self) -> None:
        """只有 1 位真人时，陪练的准备状态不能代替真人触发自动收盘。"""
        game = Game(seed=20260601)
        host = game.add_player("调试员", host=True)
        game.configure_simulated(host.id, True)
        self.assertTrue(all(bot.ready for bot in game.simulated_players()))
        self.assertFalse(game.set_ready(host.id, True))
        self.assertEqual(game.day, 1)
        self.assertIsNone(game.last_report)
        view = game.view_for(host.id)
        self.assertEqual(view["humanCount"], 1)
        self.assertTrue(view["me"]["ready"])
        self.assertEqual(
            sum(1 for item in view["players"] if not item["isSimulated"] and item["ready"]),
            1,
        )

        guest = game.add_player("房友")
        self.assertFalse(game.set_ready(host.id, True))
        self.assertEqual(game.day, 1)
        self.assertIsNone(game.last_report)
        self.assertTrue(game.set_ready(guest.id, True))
        self.assertEqual(game.day, 2)
        self.assertEqual(game.last_report["reason"], "all_ready")

    def test_15_autopilot_controls_my_real_seat_with_same_rules(self) -> None:
        """“托管我自己”：真人席位由模拟策略代操作，仍按真人条件和同一套规则结算。"""
        game = Game(seed=20260601)
        host = game.add_player("托管调试员", host=True)
        game.configure_simulated(host.id, True)
        self.assertGameError("BAD_INPUT", game.configure_autopilot, host.id, "yes")
        self.assertGameError("FORBIDDEN", game.configure_autopilot, game.simulated_players()[0].id, True)

        result = game.configure_autopilot(host.id, True)
        self.assertTrue(result["enabled"])
        self.assertTrue(result["autopilot"])
        self.assertTrue(result["ready"])
        self.assertFalse(result["triggered"], "仅 1 位真人开启托管不能自动收盘")
        view = game.view_for(host.id)
        me = view["me"]
        self.assertFalse(me["isSimulated"], "托管不改变我的真人席位")
        self.assertTrue(me["autopilot"])
        self.assertTrue(me["isHost"])
        self.assertTrue(me["ready"])
        self.assertEqual(me["style"], "均衡派")
        self.assertEqual(view["autopilotCount"], 1)
        self.assertEqual(view["humanCount"], 1)
        self.assertEqual(view["simulatedCount"], 4)
        self.assertIsNotNone(me["arena"])
        self.assertIsNotNone(me["peerOrder"])
        self.assertIsNone(me["systemOrder"], "系统盘按席位轮换补货，D1 不轮到 1 号位")
        self.assertGreater(me["frozen"]["total"], 0)
        self.assertIsNone(game.last_report)
        self.assertEqual(game.day, 1)
        host_row = next(p for p in view["players"] if p["id"] == host.id)
        self.assertTrue(host_row["autopilot"])
        self.assertFalse(host_row["isSimulated"])
        self.assertEqual(sum(1 for p in view["players"] if p["isSimulated"]), 4)

        # 托管期间，我这个真人不能手动改单/准备，也不能改模拟陪练开关
        self.assertGameError("AUTOPILOT_LOCKED", game.clear_arena, host.id)
        self.assertGameError("AUTOPILOT_LOCKED", game.clear_peer_order, host.id)
        self.assertGameError("AUTOPILOT_LOCKED", game.clear_system_order, host.id)
        self.assertGameError("AUTOPILOT_LOCKED", game.set_ready, host.id, False)
        self.assertGameError("AUTOPILOT_LOCKED", game.set_arena, host.id, "up", ARENA_MIN_STAKE)
        self.assertGameError(
            "READY_LOCKED", game.configure_simulated, host.id, False
        )

        # 另一位真人入座并准备：我的托管准备仍算真人准备，触发系统自动收盘
        guest = game.add_player("真人房友")
        self.assertEqual(game.day, 1)
        self.assertTrue(game.set_ready(guest.id, True))
        self.assertEqual(game.day, 2)
        report = game.last_report
        self.assertIsNotNone(report)
        self.assertEqual(report["reason"], "all_ready")
        # 入座与收盘会重新安排下一日；我的真人席位继续被托管并带托管台账
        view2 = game.view_for(host.id)
        self.assertTrue(view2["me"]["autopilot"])
        self.assertTrue(view2["me"]["ready"])
        self.assertIsNotNone(view2["me"]["arena"])
        self.assertIsNotNone(view2["me"]["peerOrder"])
        host_marks = []
        # 系统盘只轮换补货：D3 才轮到 1 号位，届时托管台账里应能看到我的系统单。
        game.force_close(host.id)
        game.force_close(host.id)
        day3_report = game.last_report
        self.assertEqual(game.day, 4)
        for fill in day3_report["systemFills"]:
            if fill["name"] == host.name:
                host_marks.append((fill["simulated"], fill["autopilot"]))
        self.assertTrue(host_marks, "轮换到我的托管系统单应出现在收盘台账")
        self.assertTrue(all((sim, auto) == (False, True) for sim, auto in host_marks))
        arena_people = report["arena"]["winners"] + report["arena"]["losers"] + report["arena"]["refunds"]
        host_arena = [p for p in arena_people if p["name"] == host.name]
        self.assertTrue(host_arena, "首日托管擂台票应出现在收盘台账")
        self.assertTrue(all((p["simulated"], p["autopilot"]) == (False, True) for p in host_arena))

        # 关闭托管：释放当天自动计划与冻结、取消准备，交还手动
        view2 = game.view_for(host.id)
        frozen_before = view2["me"]["frozen"]["total"]
        self.assertGreater(frozen_before, 0)
        result = game.configure_autopilot(host.id, False)
        self.assertFalse(result["autopilot"])
        self.assertFalse(result["ready"])
        self.assertFalse(result["triggered"])
        view3 = game.view_for(host.id)
        me3 = view3["me"]
        self.assertFalse(me3["autopilot"])
        self.assertFalse(me3["isSimulated"])
        self.assertFalse(me3["ready"])
        self.assertEqual(me3["style"], "")
        self.assertIsNone(me3["arena"])
        self.assertIsNone(me3["peerOrder"])
        self.assertIsNone(me3["systemOrder"])
        self.assertEqual(me3["frozen"]["total"], 0)
        self.assertEqual(view3["autopilotCount"], 0)
        self.assertFalse(game.set_ready(host.id, True), "另一位真人尚未准备，不应自动收盘")
        game.set_ready(host.id, False)
        game.set_arena(host.id, "down", ARENA_MIN_STAKE)
        self.assertEqual(game.view_for(host.id)["me"]["arena"]["side"], "down")
        game.clear_arena(host.id)
        # 再次开启：接管当天手动内容并回到托管准备
        again = game.configure_autopilot(host.id, True)
        self.assertTrue(again["autopilot"])
        self.assertTrue(again["ready"])
        view4 = game.view_for(host.id)
        self.assertTrue(view4["me"]["autopilot"])
        self.assertIsNotNone(view4["me"]["arena"])
        self.assertIsNotNone(view4["me"]["peerOrder"])
        # 幂等
        idem = game.configure_autopilot(host.id, True)
        self.assertTrue(idem["autopilot"])
        self.assertFalse(idem["triggered"])

        # 重开演示保留托管设置并重新策划 D1
        game.reset(host.id, seed=20260602)
        self.assertEqual(game.day, 1)
        self.assertIsNone(game.last_report)
        view5 = game.view_for(host.id)
        self.assertTrue(view5["me"]["autopilot"])
        self.assertTrue(view5["me"]["ready"])
        self.assertIsNotNone(view5["me"]["arena"])
        self.assertIsNotNone(view5["me"]["peerOrder"])

        # 还有一位未准备真人时，另一位真人开启托管不会触发全员准备；最后那位准备才触发
        guest2 = game.add_player("真人二号")
        game.reset(host.id, seed=20260603)
        self.assertTrue(game.view_for(host.id)["me"]["ready"], "重置后托管的我仍代准备")
        result = game.configure_autopilot(guest2.id, True)
        self.assertTrue(result["autopilot"])
        self.assertTrue(result["ready"])
        self.assertFalse(result["triggered"], "还有未准备真人，不能自动收盘")
        self.assertTrue(game.set_ready(guest.id, True))
        self.assertEqual(game.day, 2)
        self.assertEqual(game.last_report["reason"], "all_ready")
        self.assertEqual(game.view_for(guest2.id)["humanCount"], 3)
        self.assertEqual(game.view_for(guest2.id)["autopilotCount"], 2)


if __name__ == "__main__":
    unittest.main(verbosity=2)
