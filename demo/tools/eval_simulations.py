#!/usr/bin/env python3
"""玩家盘（PvP 房）自动评测：多场景、多随机种子的规则模拟。

评测的是“规则与策略在长期运行中的表现”，不是美术或浏览器体验：
- 70/30 结构：多空擂台、玩家盘限价、系统盘各自的实际价值占比；
- 市场参与：三类玩法的活跃天数、平均成交/下注笔数；
- 经济健康：玩家收益分布、基尼系数、重大亏损、指数稳定性；
- 规则不变量：现金/冻结/持股不为负、擂台零和、接口字段一致。

只依赖标准库与 pvp_engine，输出纯 JSON，供 tools/evaluate.py 汇总。
"""

from __future__ import annotations

import argparse
import json
import math
import statistics
import sys
import time
from pathlib import Path
from typing import Any

ROOT = Path(__file__).resolve().parent.parent
if str(ROOT) not in sys.path:
    sys.path.insert(0, str(ROOT))

from pvp_engine import Game, STOCK_ORDER  # noqa: E402


TARGET_MIX = {"arena": 0.40, "peer": 0.30, "system": 0.30}

SCENARIOS = (
    {"key": "solo_sims", "label": "单人 + 4 位模拟陪练（默认单人调试）", "humans": 1, "sims": 4, "weight": 0.45},
    {"key": "duo_sims", "label": "2 位真人（托管）+ 3 位模拟陪练", "humans": 2, "sims": 3, "weight": 0.35},
    {"key": "five_humans", "label": "5 位真人（全部托管，无陪练）", "humans": 5, "sims": 0, "weight": 0.20},
)
DEFAULT_SEEDS = (101, 202, 303, 404)
DEFAULT_DAYS = 24


def gini(values: list[float]) -> float:
    ordered = sorted(values)
    count = len(ordered)
    total = sum(ordered)
    if count == 0 or total <= 0:
        return 0.0
    weighted = sum((2 * index - count + 1) * value for index, value in enumerate(ordered))
    return weighted / (count * total)


def _run_scenario(scenario: dict[str, Any], seed: int, days: int) -> dict[str, Any]:
    """建立房间、全部交给自动策略，然后连续运行 days 个交易日。

    reset(host, seed) 会保留玩家/模拟/托管设置并把账户、市场与当日计划恢复到 D1，
    避免配置托管时最后一位真人的“全员就绪”提前触发收盘。
    """
    game = Game(seed=seed)
    host = None
    humans = []
    for index in range(int(scenario["humans"])):
        player = game.add_player(f"评测真人{index + 1}", host=(index == 0))
        humans.append(player)
        if host is None:
            host = player
    if scenario["sims"]:
        game.configure_simulated(host.id, True)
    for player in humans:
        game.configure_autopilot(player.id, True)
    game.reset(host.id, seed=seed)

    totals = {"arena": 0, "peer": 0, "system": 0}
    fees = 0
    arena_entries = 0
    peer_trades = 0
    system_fills = 0
    active_days = {"arena": 0, "peer": 0, "system": 0}
    invariant_failures: list[str] = []
    daily_pvp_share: list[float] = []
    daily_index: list[float] = []

    for _ in range(days):
        before_day = game.day
        report = game.close_day(reason="eval_sim", closed_by="评测模拟")
        if report.get("day") != before_day:
            invariant_failures.append(f"D{before_day}: 收盘报告 day 不一致")
        arena = report["arena"]
        arena_value = int(arena.get("pool", 0))
        peer_value = sum(int(t["qty"]) * int(t["price"]) for t in report["peerTrades"])
        system_value = sum(int(f["gross"]) for f in report["systemFills"])
        entries = len(arena["winners"]) + len(arena["losers"]) + len(arena["refunds"])
        totals["arena"] += arena_value
        totals["peer"] += peer_value
        totals["system"] += system_value
        fees += sum(int(f["fee"]) for f in report["systemFills"])
        arena_entries += entries
        peer_trades += len(report["peerTrades"])
        system_fills += len(report["systemFills"])
        for key, present in (("arena", entries > 0), ("peer", bool(report["peerTrades"])), ("system", bool(report["systemFills"]))):
            if present:
                active_days[key] += 1
        day_total = arena_value + peer_value + system_value
        if day_total > 0:
            daily_pvp_share.append((arena_value + peer_value) / day_total)
        daily_index.append(float(report["index"]["value"]))

        # 规则不变量：不出现负余额、负冻结、负持股；擂台结算必须零和（含退款）。
        for player in game.players.values():
            if player.cash < 0:
                invariant_failures.append(f"D{before_day}: {player.name} 现金为负 {player.cash}")
            if player.reserved_cash < 0:
                invariant_failures.append(f"D{before_day}: {player.name} 冻结为负 {player.reserved_cash}")
            if player.reserved_cash > 0 and not (player.arena or player.peer_order or player.system_order):
                # 收盘后模拟玩家会被立即安排下一日操作并重新冻结；有订单时冻结可以存在。
                invariant_failures.append(f"D{before_day}: {player.name} 无订单却有冻结 {player.reserved_cash}")
            for ticker, holding in player.holdings.items():
                if int(holding["qty"]) < 0 or int(holding["cost"]) < 0:
                    invariant_failures.append(f"D{before_day}: {player.name} {ticker} 持仓为负")
                if int(player.reserved_shares.get(ticker, 0)) > int(holding["qty"]):
                    invariant_failures.append(f"D{before_day}: {player.name} {ticker} 冻结股数超过持仓")
        if not arena.get("refunded"):
            net = sum(int(x["net"]) for x in arena["winners"]) + sum(int(x["net"]) for x in arena["losers"])
            if net != 0:
                invariant_failures.append(f"D{before_day}: 擂台净额不为零 {net}")
        elif any(int(x["net"]) != 0 or int(x["payout"]) != int(x["stake"]) for x in arena["refunds"]):
            invariant_failures.append(f"D{before_day}: 退款不是原额")

    equities = [float(game._equity(player)) for player in game.players.values()]
    returns = [(equity - 10000.0) / 100.0 for equity in equities]
    index_peak = 1000.0
    max_drawdown = 0.0
    for value in daily_index:
        index_peak = max(index_peak, value)
        max_drawdown = max(max_drawdown, (index_peak - value) / index_peak)
    total = totals["arena"] + totals["peer"] + totals["system"]
    return {
        "scenario": scenario["key"],
        "label": scenario["label"],
        "seed": seed,
        "days": days,
        "players": len(game.players),
        "humans": int(scenario["humans"]),
        "sims": int(scenario["sims"]),
        "totals": totals,
        "fees": fees,
        "counts": {"arenaEntries": arena_entries, "peerTrades": peer_trades, "systemFills": system_fills},
        "activeDays": active_days,
        "valueShare": {
            "arena": totals["arena"] / total if total else 0.0,
            "peer": totals["peer"] / total if total else 0.0,
            "system": totals["system"] / total if total else 0.0,
            "pvp": (totals["arena"] + totals["peer"]) / total if total else 0.0,
        },
        "dailyPvpShareMean": statistics.fmean(daily_pvp_share) if daily_pvp_share else 0.0,
        "equities": equities,
        "returnsPct": returns,
        "gini": gini(equities),
        "minReturnPct": min(returns),
        "medianReturnPct": statistics.median(returns),
        "maxReturnPct": max(returns),
        "severeLossPlayers": sum(1 for value in returns if value < -30.0),
        "insolventPlayers": sum(1 for value in equities if value <= 0.0),
        "indexEnd": daily_index[-1] if daily_index else 1000.0,
        "indexAbsDeviation": abs((daily_index[-1] if daily_index else 1000.0) - 1000.0) / 1000.0,
        "indexMaxDrawdown": max_drawdown,
        "invariantFailures": invariant_failures,
    }


def evaluate(seeds: tuple[int, ...] = DEFAULT_SEEDS, days: int = DEFAULT_DAYS) -> dict[str, Any]:
    started = time.time()
    runs: list[dict[str, Any]] = []
    for scenario in SCENARIOS:
        for seed in seeds:
            runs.append(_run_scenario(scenario, int(seed), days))

    totals = {"arena": 0, "peer": 0, "system": 0}
    fees = 0
    count = {"arena": 0, "peer": 0, "system": 0}
    active = {"arena": 0, "peer": 0, "system": 0}
    invariant_failures: list[str] = []
    for run in runs:
        for key in totals:
            totals[key] += run["totals"][key]
            count[key] += run["counts"][f"{key}Entries" if key == "arena" else ("peerTrades" if key == "peer" else "systemFills")]
            active[key] += run["activeDays"][key]
        fees += run["fees"]
        invariant_failures.extend(f"{run['scenario']}/seed{run['seed']}: {item}" for item in run["invariantFailures"])
    total = sum(totals.values()) or 1
    shares = {key: totals[key] / total for key in totals}
    mix_deviation = 0.5 * sum(abs(shares[key] - TARGET_MIX[key]) for key in TARGET_MIX)
    scenario_days = days * len(seeds)
    total_initial_capital = sum(run["players"] * 10000 for run in runs)
    run_weight = {item["key"]: item["weight"] for item in SCENARIOS}
    weighted = {key: 0.0 for key in runs[0]["valueShare"]}
    for run in runs:
        weight = run_weight[run["scenario"]] / len(seeds)
        for key, value in run["valueShare"].items():
            weighted[key] += value * weight
    aggregate = {
        "runs": len(runs),
        "daysPerRun": days,
        "seeds": list(seeds),
        "totals": totals,
        "shares": shares,
        "weightedShares": weighted,
        "pvpValueShare": shares["arena"] + shares["peer"],
        "targetMix": TARGET_MIX,
        "mixDeviation": mix_deviation,
        "arenaActiveRate": active["arena"] / (scenario_days * len(SCENARIOS)) if runs else 0.0,
        "peerActiveRate": active["peer"] / (scenario_days * len(SCENARIOS)) if runs else 0.0,
        "systemActiveRate": active["system"] / (scenario_days * len(SCENARIOS)) if runs else 0.0,
        "avgArenaEntriesPerDay": count["arena"] / (scenario_days * len(SCENARIOS)) if runs else 0.0,
        "avgPeerTradesPerDay": count["peer"] / (scenario_days * len(SCENARIOS)) if runs else 0.0,
        "avgSystemFillsPerDay": count["system"] / (scenario_days * len(SCENARIOS)) if runs else 0.0,
        "giniMean": statistics.fmean(run["gini"] for run in runs),
        "giniMax": max(run["gini"] for run in runs),
        "worstPlayerReturnPct": min(run["minReturnPct"] for run in runs),
        "worstRunMedianReturnPct": min(run["medianReturnPct"] for run in runs),
        "averageRunMedianReturnPct": statistics.fmean(run["medianReturnPct"] for run in runs),
        "severeLossPlayerRate": sum(run["severeLossPlayers"] for run in runs) / sum(run["players"] for run in runs),
        "insolventPlayers": sum(run["insolventPlayers"] for run in runs),
        "indexAbsDeviationMean": statistics.fmean(run["indexAbsDeviation"] for run in runs),
        "indexAbsDeviationMax": max(run["indexAbsDeviation"] for run in runs),
        "indexMaxDrawdownMax": max(run["indexMaxDrawdown"] for run in runs),
        "feeTotal": fees,
        "feeBurdenPct": fees / total_initial_capital * 100.0 if total_initial_capital else 0.0,
        "invariantFailureCount": len(invariant_failures),
        "invariantFailures": invariant_failures[:20],
    }
    by_scenario = {}
    for scenario in SCENARIOS:
        subset = [run for run in runs if run["scenario"] == scenario["key"]]
        sub_total = {key: sum(run["totals"][key] for run in subset) for key in totals}
        grand = sum(sub_total.values()) or 1
        by_scenario[scenario["key"]] = {
            "label": scenario["label"],
            "weight": scenario["weight"],
            "shareArena": sub_total["arena"] / grand,
            "sharePeer": sub_total["peer"] / grand,
            "shareSystem": sub_total["system"] / grand,
            "pvpShare": (sub_total["arena"] + sub_total["peer"]) / grand,
            "avgPeerTradesPerDay": sum(run["counts"]["peerTrades"] for run in subset) / (days * len(subset)),
            "avgArenaEntriesPerDay": sum(run["counts"]["arenaEntries"] for run in subset) / (days * len(subset)),
            "avgSystemFillsPerDay": sum(run["counts"]["systemFills"] for run in subset) / (days * len(subset)),
            "giniMean": statistics.fmean(run["gini"] for run in subset),
            "worstPlayerReturnPct": min(run["minReturnPct"] for run in subset),
        }
    return {
        "generatedAt": time.strftime("%Y-%m-%dT%H:%M:%S%z"),
        "elapsedSec": round(time.time() - started, 3),
        "daysPerRun": days,
        "seeds": list(seeds),
        "scenarios": [dict(item) for item in SCENARIOS],
        "aggregate": aggregate,
        "byScenario": by_scenario,
        "runs": runs,
    }


def main() -> int:
    parser = argparse.ArgumentParser(description="PvP 房多场景规则模拟评测")
    parser.add_argument("--seed", type=int, action="append", dest="seeds", help="可重复指定随机种子")
    parser.add_argument("--days", type=int, default=DEFAULT_DAYS, help="每个场景的天数")
    parser.add_argument("--json", action="store_true", help="直接输出 JSON")
    args = parser.parse_args()
    seeds = tuple(args.seeds) if args.seeds else DEFAULT_SEEDS
    result = evaluate(seeds, max(1, args.days))
    if args.json:
        print(json.dumps(result, ensure_ascii=False, indent=2))
    else:
        agg = result["aggregate"]
        print(f"模拟完成：{agg['runs']} 轮 × {agg['daysPerRun']} 日，耗时 {result['elapsedSec']}s")
        print(f"  实际结构：擂台 {agg['shares']['arena']*100:.1f}% / 玩家盘 {agg['shares']['peer']*100:.1f}% / 系统 {agg['shares']['system']*100:.1f}%")
        print(f"  PvP 价值占比 {agg['pvpValueShare']*100:.1f}%（目标 70%），结构偏差 {agg['mixDeviation']*100:.1f}pt")
        print(f"  活跃率：擂台 {agg['arenaActiveRate']*100:.0f}% / 玩家盘 {agg['peerActiveRate']*100:.0f}% / 系统 {agg['systemActiveRate']*100:.0f}%")
        print(f"  平均每日：擂台 {agg['avgArenaEntriesPerDay']:.1f} 人次 · 玩家盘 {agg['avgPeerTradesPerDay']:.1f} 笔 · 系统盘 {agg['avgSystemFillsPerDay']:.1f} 笔")
        print(f"  基尼 {agg['giniMean']:.3f}（max {agg['giniMax']:.3f}）；最差单人收益 {agg['worstPlayerReturnPct']:.1f}%；严重亏损率 {agg['severeLossPlayerRate']*100:.1f}%；指数最大偏离 {agg['indexAbsDeviationMax']*100:.1f}%")
        print(f"  规则不变量失败：{agg['invariantFailureCount']}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
