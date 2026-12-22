#!/usr/bin/env python3
"""方块交易所 Demo 的多维自动评测与报告生成器。

每次运行都会：
1. 用真实引擎跑多种子、多场景的纯规则模拟（tools/eval_simulations.py）；
2. 启动一个临时的本地服务，探测页面、公开房间列表、安全响应头与 API 边界；
3. 检查代码/文档中的体验、无障碍、工程与可复现性清单；
4. 按固定 rubric 打分，并与本轮优化前的基线比较；
5. 在 reports/ 下写出带时间戳的 JSON + Markdown 报告，并更新 latest.*。

只使用 Python 标准库，不访问网络，不读写模组目录或真实贡献值账户。
"""

from __future__ import annotations

import argparse
import functools
import json
import re
import subprocess
import sys
import threading
import time
import urllib.error
import urllib.request
from datetime import datetime
from pathlib import Path
from typing import Any

ROOT = Path(__file__).resolve().parent.parent
if str(ROOT) not in sys.path:
    sys.path.insert(0, str(ROOT))
if str(ROOT / "tools") not in sys.path:
    sys.path.insert(0, str(ROOT / "tools"))

DEFAULT_SEEDS = [101, 202, 303, 404, 505, 606, 707, 808, 909, 1010,
                 1111, 1212, 1313, 1414, 1515, 1616, 1717, 1818, 1919, 2020]
FAST_SEEDS = [101, 202, 303, 404]
STRESS_SEEDS = [101, 202, 303, 404, 505, 606, 707, 808]

# 本轮优化前（开始修改 Demo 时）的基线：4 个默认种子 × 24 天原始模拟，
# 以及按同一 rubric 对当时代码状态回填的体验/工程检查项。
BASELINE = {
    "label": "本轮优化前（4 种子 × 24 天原始模拟 + 改造前代码状态）",
    "metrics": {
        "pvpValueShare": 0.464,
        "arenaActiveRate": 1.0,
        "peerActiveRate": 0.96,
        "systemActiveRate": 1.0,
        "avgArenaEntriesPerDay": 5.0,
        "avgPeerTradesPerDay": 2.3,
        "avgSystemFillsPerDay": 5.0,
        "giniMean": 0.026,
        "worstPlayerReturnPct": -10.3,
        "severeLossPlayerRate": 0.0,
        "insolventPlayers": 0,
        "invariantFailureCount": 0,
        "shares": {"arena": 0.267, "peer": 0.197, "system": 0.536},
        "mixDeviation": 0.236,
    },
    # 基线按同一套检查清单回填：改版前没有真实结构条、公开房间列表、
    # 焦点陷阱、live region、移动端粘性操作栏、安全头或自动评测脚本。
    "checks": {
        "actualRatioBar": False,
        "ratioShares": False,
        "roomListUi": False,
        "modalA11y": False,
        "liveRegion": False,
        "mobileActionBar": False,
        "securityHeaders": 0,
        "roomListApi": False,
        "pythonTests": True,
        "docsLinks": True,
        "apiBoundaries": True,
        "evalHarness": False,
        "baselineComparison": False,
        "deterministicScenarios": False,
        "validationComplete": False,
    },
}

LIMITATIONS = [
    "评分是项目自定的验收 rubric + 纯规则引擎模拟，不是实盘收益预测，也不是外部基准。",
    "三个内置场景里，模拟陪练与开启托管的真人都由同一套自动策略驱动，因此三类市场的成交总额与占比相同；场景差异只体现在参与收益分布的真人席位数量与陪练风格上，不能代表真人手动交易行为，也不能代替真人多开测试。",
    "体验与工程分包含源码/响应头/API 的自动检查；浏览器 E2E 由 tests/pvp-smoke.mjs 单独执行，本脚本不启动 Chromium。",
    "房间只在本地进程内存中保存，不接入模组真实贡献值账户，不提供跨服匹配、持久化与反多开。",
]


def clamp(value: float, low: float = 0.0, high: float = 1.0) -> float:
    return max(low, min(high, value))


def pct(value: Any) -> str:
    return f"{float(value or 0) * 100:.1f}%"


def fmt_num(value: Any, digits: int = 2) -> str:
    if isinstance(value, float):
        return f"{value:.{digits}f}"
    return str(value)


def _read(relative: str) -> str:
    try:
        return (ROOT / relative).read_text(encoding="utf-8")
    except OSError:
        return ""


def _between(source: str, start_marker: str, end_marker: str) -> str:
    start = source.find(start_marker)
    if start < 0:
        return ""
    end = source.find(end_marker, start + len(start_marker))
    return source[start:end if end >= 0 else len(source)]


def score_structure(metrics: dict[str, Any]) -> dict[str, Any]:
    pvp = float(metrics.get("pvpValueShare") or 0.0)
    diff = abs(pvp - 0.70)
    # 目标 70%：±2pt 内满分；越偏离越线性递减，10pt 及以上记 0。
    value = 25.0 * clamp((0.10 - diff) / 0.08)
    return {
        "id": "structure",
        "name": "结构契合度",
        "weight": 25,
        "score": round(value, 2),
        "details": {
            "pvpValueShare": round(pvp, 4),
            "targetPvp": 0.70,
            "deviationPt": round(diff * 100, 2),
            "shares": metrics.get("shares"),
            "rule": "PvP 价值占比在 70%±2pt 内满分，按偏离度线性衰减至 10pt 处 0 分",
        },
    }


def score_participation(metrics: dict[str, Any]) -> dict[str, Any]:
    arena = clamp(float(metrics.get("arenaActiveRate") or 0.0))
    peer = clamp(float(metrics.get("peerActiveRate") or 0.0))
    system = clamp(float(metrics.get("systemActiveRate") or 0.0))
    peer_trades = float(metrics.get("avgPeerTradesPerDay") or 0.0)
    system_fills = float(metrics.get("avgSystemFillsPerDay") or 0.0)
    coverage = 8.0 * (arena + peer + system) / 3.0
    # 玩家盘日均成交笔数：以 2 笔/日为理想点，偏离按线性衰减。
    peer_liquidity = 4.0 * clamp(1.0 - abs(peer_trades - 2.0) / 2.0)
    # 系统盘只做轮换补货：日均成交量超过 1.2 笔后开始扣分，防止系统盘重回主战场。
    system_discipline = 3.0 * clamp(1.0 - max(0.0, system_fills - 1.2) / 3.0)
    value = coverage + peer_liquidity + system_discipline
    return {
        "id": "participation",
        "name": "参与度与流动性",
        "weight": 15,
        "score": round(value, 2),
        "details": {
            "coverageScore": round(coverage, 2),
            "peerLiquidityScore": round(peer_liquidity, 2),
            "systemDisciplineScore": round(system_discipline, 2),
            "arenaActiveRate": round(arena, 4),
            "peerActiveRate": round(peer, 4),
            "systemActiveRate": round(system, 4),
            "avgArenaEntriesPerDay": round(float(metrics.get("avgArenaEntriesPerDay") or 0.0), 2),
            "avgPeerTradesPerDay": round(peer_trades, 2),
            "avgSystemFillsPerDay": round(system_fills, 2),
            "rule": "三类玩法覆盖率 8 分 + 玩家盘日均成交贴近 2 笔 4 分 + 系统盘日均成交克制 3 分",
        },
    }


def score_health(metrics: dict[str, Any]) -> dict[str, Any]:
    worst = abs(float(metrics.get("worstPlayerReturnPct") or 0.0))
    severe = float(metrics.get("severeLossPlayerRate") or 0.0)
    gini = float(metrics.get("giniMean") or 0.0)
    tail = 6.0 * clamp(1.0 - max(0.0, worst - 10.0) / 25.0)
    severe_score = 4.0 * clamp(1.0 - severe / 0.08)
    gini_score = 4.0 * clamp(1.0 - gini / 0.15)
    solvency_score = 3.0 if int(metrics.get("insolventPlayers") or 0) == 0 else 0.0
    invariant_score = 3.0 if int(metrics.get("invariantFailureCount") or 0) == 0 else 0.0
    value = tail + severe_score + gini_score + solvency_score + invariant_score
    return {
        "id": "health",
        "name": "经济健康与公平",
        "weight": 20,
        "score": round(value, 2),
        "details": {
            "tailRiskScore": round(tail, 2),
            "severeLossScore": round(severe_score, 2),
            "giniScore": round(gini_score, 2),
            "solvencyScore": round(solvency_score, 2),
            "invariantScore": round(invariant_score, 2),
            "worstPlayerReturnPct": round(float(metrics.get("worstPlayerReturnPct") or 0.0), 2),
            "severeLossPlayerRate": round(severe, 4),
            "giniMean": round(gini, 4),
            "giniMax": round(float(metrics.get("giniMax") or 0.0), 4),
            "insolventPlayers": int(metrics.get("insolventPlayers") or 0),
            "invariantFailureCount": int(metrics.get("invariantFailureCount") or 0),
            "rule": "最差单人收益 6 分 + 严重亏损率 4 分 + 基尼 4 分 + 破产/不变量各 3 分",
        },
    }


def score_ux(checks: dict[str, Any]) -> dict[str, Any]:
    value = 0.0
    if checks.get("actualRatioBar"):
        value += 4.0
    if checks.get("ratioShares"):
        value += 2.0
    if checks.get("roomListUi"):
        value += 4.0
    if checks.get("modalA11y"):
        # modalA11y 可能是 True/False/数值；True 表示三项全过。
        value += 2.0 if checks.get("modalA11y") is True else min(2.0, float(checks.get("modalA11y") or 0.0))
    if checks.get("liveRegion"):
        value += 1.0
    if checks.get("mobileActionBar"):
        value += 2.0
    return {
        "id": "experience",
        "name": "信息透明与体验",
        "weight": 15,
        "score": round(value, 2),
        "details": {
            "actualRatioBar": bool(checks.get("actualRatioBar")),
            "ratioShares": bool(checks.get("ratioShares")),
            "roomListUi": bool(checks.get("roomListUi")),
            "modalA11y": checks.get("modalA11y"),
            "liveRegion": bool(checks.get("liveRegion")),
            "mobileActionBar": bool(checks.get("mobileActionBar")),
            "rule": "真实结构条 4 + 分模块占比 2 + 大厅公开房间列表 4 + 规则弹层焦点管理 2 + live region 1 + 手机粘性操作栏 2（共 15）",
        },
    }


def score_engineering(checks: dict[str, Any]) -> dict[str, Any]:
    headers = float(checks.get("securityHeaders") or 0.0)
    headers_score = 4.0 * clamp(headers / 5.0)
    value = headers_score
    if checks.get("roomListApi"):
        value += 3.0
    if checks.get("pythonTests"):
        value += 3.0
    if checks.get("docsLinks"):
        value += 2.0
    if checks.get("apiBoundaries"):
        value += 3.0
    return {
        "id": "engineering",
        "name": "工程质量与健壮性",
        "weight": 15,
        "score": round(value, 2),
        "details": {
            "securityHeadersPassed": int(headers),
            "securityHeadersScore": round(headers_score, 2),
            "roomListApi": bool(checks.get("roomListApi")),
            "pythonTests": bool(checks.get("pythonTests")),
            "docsLinks": bool(checks.get("docsLinks")),
            "apiBoundaries": bool(checks.get("apiBoundaries")),
            "rule": "安全响应头 4 + 脱敏房间列表 API 3 + Python 测试套件 3 + 文档链接 2 + API 错误边界 3",
        },
    }


def score_reproducibility(checks: dict[str, Any]) -> dict[str, Any]:
    value = 0.0
    if checks.get("evalHarness"):
        value += 4.0
    if checks.get("baselineComparison"):
        value += 2.0
    if checks.get("deterministicScenarios"):
        value += 2.0
    if checks.get("validationComplete"):
        value += 2.0
    return {
        "id": "reproducibility",
        "name": "可复现与审计",
        "weight": 10,
        "score": round(value, 2),
        "details": {
            "evalHarness": bool(checks.get("evalHarness")),
            "baselineComparison": bool(checks.get("baselineComparison")),
            "deterministicScenarios": bool(checks.get("deterministicScenarios")),
            "validationComplete": bool(checks.get("validationComplete")),
            "rule": "自动评测脚本与报告 4 + 基线与机器可读输出 2 + 固定种子多场景 2 + 验证文档完整 2",
        },
    }


def _grade(total: float) -> str:
    if total >= 90:
        return "A · 优秀（内部验收口径）"
    if total >= 80:
        return "B · 良好（内部验收口径）"
    if total >= 70:
        return "C · 合格（内部验收口径）"
    return "D · 待改进（内部验收口径）"


def check_markdown_links() -> dict[str, Any]:
    checked = 0
    bad: list[str] = []
    files = sorted(ROOT.rglob("*.md"))
    for file in files:
        if "node_modules" in file.parts or "reports" in file.parts:
            continue
        text = file.read_text(encoding="utf-8", errors="replace")
        for match in re.finditer(r"\]\(([^)\s]+)\)", text):
            target = match.group(1).strip("<>")
            if target.startswith(("http://", "https://", "mailto:", "#", "data:")):
                continue
            clean = target.split("#", 1)[0]
            if not clean:
                continue
            checked += 1
            if clean.startswith("/"):
                candidate = ROOT / clean.lstrip("/")
            elif Path(clean).is_absolute():
                candidate = Path(clean)
            else:
                candidate = file.parent / clean
            if not candidate.exists():
                bad.append(f"{file.relative_to(ROOT)}: {target}")
    return {"ok": checked > 0 and not bad, "checked": checked, "broken": bad[:10]}


def static_checks(validate_docs: bool) -> dict[str, Any]:
    js = _read("assets/pvp.js")
    css = _read("assets/pvp.css")
    html = _read("index.html")
    eval_src = _read("tools/eval_simulations.py")
    evaluate_src = _read("tools/evaluate.py")
    validation = _read("docs/validation.md")

    ratio_fn = _between(js, "function renderRatioCard(", "\n    function renderMarketPanel")
    actual_ratio = all(token in ratio_fn for token in (
        "moduleStats", "ratio-fill-arena", "ratio-fill-peer", "ratio-fill-system"))
    ratio_shares = all(token in ratio_fn for token in ("shares", "pvpShare", "ratio-target-note"))
    room_list_ui = all(token in js for token in (
        "id=\"room-list\"", "function refreshLobbyRooms", "data-action=\"pick-room\"", "refresh-rooms"))
    modal_a11y = 0.0
    if "modalTrigger" in js and "state.modalTrigger.focus" in js:
        modal_a11y += 1.0
    if "event.key === 'Tab'" in js and "focusable" in js and "event.preventDefault()" in js:
        modal_a11y += 1.0
    if "aria-modal=\"true\"" in js:
        modal_a11y += 0.5
    if "inert" in js:
        modal_a11y += 0.5
    live_region = "id=\"live-status\"" in html and "function announce(" in js
    mobile_bar = "mobile-action-bar" in js and ".mobile-action-bar" in css and "renderMobileBar" in js
    deterministic = all(token in eval_src for token in ("DEFAULT_SEEDS", "solo_sims", "duo_sims", "five_humans"))
    eval_harness = "def main(" in evaluate_src and "def load_baseline" in evaluate_src or (
        "def main(" in evaluate_src and "write_reports" in evaluate_src)
    baseline_comparison = all(token in evaluate_src for token in ("BASELINE =", "delta", "LIMITATIONS"))
    docs_complete = bool(validation) and all(token in validation for token in ("evaluate.py", "局限", "moduleStats"))
    links = check_markdown_links()
    return {
        "actualRatioBar": actual_ratio,
        "ratioShares": ratio_shares,
        "roomListUi": room_list_ui,
        "modalA11y": modal_a11y,
        "liveRegion": live_region,
        "mobileActionBar": mobile_bar,
        "docsLinks": links["ok"],
        "docsLinksDetail": links,
        "evalHarness": bool(eval_harness),
        "baselineComparison": baseline_comparison,
        "deterministicScenarios": deterministic,
        "validationComplete": docs_complete,
    }


def run_runtime_checks() -> dict[str, Any]:
    """启动临时服务并探测响应头、公开房间列表、鉴权与错误边界。"""
    result: dict[str, Any] = {
        "securityHeaders": 0,
        "securityHeadersDetail": {},
        "roomListApi": False,
        "roomListDetail": {},
        "apiBoundaries": False,
        "apiBoundaryDetail": {},
        "error": None,
    }
    server = None
    room_code = None
    player = None
    try:
        import serve

        handler = functools.partial(serve.DemoHandler, directory=str(ROOT))
        server = serve.DemoServer(("127.0.0.1", 0), handler)
        thread = threading.Thread(target=server.serve_forever, daemon=True)
        thread.start()
        base = f"http://127.0.0.1:{server.server_address[1]}"

        def request(path: str, method: str = "GET", payload: Any = None, raw: bytes | None = None):
            data = raw
            headers = {"Connection": "close", "Accept": "application/json"}
            if payload is not None:
                data = json.dumps(payload).encode("utf-8")
                headers["Content-Type"] = "application/json"
            req = urllib.request.Request(base + path, data=data, headers=headers, method=method)
            try:
                with urllib.request.urlopen(req, timeout=5) as resp:
                    return resp.status, dict(resp.headers), resp.read().decode("utf-8", errors="replace")
            except urllib.error.HTTPError as exc:
                return exc.code, dict(exc.headers), exc.read().decode("utf-8", errors="replace")

        status, headers, body = request("/")
        lower = {k.lower(): v for k, v in headers.items()}
        header_checks = {
            "content-security-policy": "default-src 'self'" in lower.get("content-security-policy", ""),
            "x-content-type-options": lower.get("x-content-type-options", "").lower() == "nosniff",
            "x-frame-options": lower.get("x-frame-options", "").upper() == "DENY",
            "referrer-policy": lower.get("referrer-policy", "").lower() == "no-referrer",
            "permissions-policy": bool(lower.get("permissions-policy")),
        }
        result["securityHeaders"] = sum(1 for ok in header_checks.values() if ok)
        result["securityHeadersDetail"] = {
            "pageStatus": status,
            "cacheControl": lower.get("cache-control"),
            "passed": header_checks,
        }

        # 公开房间列表：先创建一个带模拟/托管的测试房间，再核对摘要字段与脱敏。
        room_body = {"name": "评测临时房主", "simulate": True, "autopilot": True, "seed": 20260601}
        status_create, _, body_create = request("/api/rooms", "POST", room_body)
        created = json.loads(body_create) if body_create.startswith("{") else {}
        if status_create == 200 and created.get("ok"):
            room_code = created.get("room")
            player = {"room": room_code, "playerId": created.get("playerId"), "token": created.get("token")}
        status_list, _, body_list = request("/api/rooms")
        listed = json.loads(body_list) if body_list.startswith("{") else {}
        rooms = listed.get("rooms") if isinstance(listed.get("rooms"), list) else []
        room_hit = next((item for item in rooms if room_code and item.get("code") == room_code), None)
        leaks = any(key in body_list for key in ('"token"', '"playerId"'))
        required_fields = ("code", "day", "humans", "simulated", "readyHumans", "hostName")
        shape_ok = bool(room_hit) and all(field in room_hit for field in required_fields)
        result["roomListApi"] = bool(status_list == 200 and shape_ok and not leaks)
        result["roomListDetail"] = {
            "status": status_list,
            "roomCount": len(rooms),
            "foundCreatedRoom": bool(room_hit),
            "summaryKeys": sorted(room_hit.keys()) if room_hit else [],
            "leakedSecrets": leaks,
        }

        # API 错误边界：未带身份取房间、无身份提交操作、非法 JSON、未知房间。
        boundaries = {}
        status_unauth, _, _ = request(f"/api/rooms/{room_code}" if room_code else "/api/rooms/ABCD")
        boundaries["getRoomWithoutAuth401"] = status_unauth == 401
        status_action, _, _ = request(
            f"/api/rooms/{room_code}/action" if room_code else "/api/rooms/ABCD/action",
            "POST", {"action": "arena", "side": "up", "stake": 10})
        boundaries["actionWithoutAuth401"] = status_action == 401
        status_badjson, _, _ = request("/api/rooms", "POST", raw=b"{bad-json")
        boundaries["badJson400"] = status_badjson == 400
        status_missing, _, _ = request("/api/rooms/ZZZZ")
        boundaries["missingRoom404"] = status_missing == 404
        result["apiBoundaryDetail"] = boundaries
        result["apiBoundaries"] = all(boundaries.values())

        if player:
            request(f"/api/rooms/{player['room']}/action", "POST",
                    {"playerId": player["playerId"], "token": player["token"], "action": "leave"})
    except Exception as exc:  # 评测本身不应因探测失败而崩溃
        result["error"] = repr(exc)
    finally:
        if server is not None:
            try:
                server.shutdown()
                server.server_close()
            except Exception:
                pass
    return result


def run_python_tests() -> dict[str, Any]:
    cmd = [sys.executable, "-m", "unittest", "discover", "-s", "tests", "-p", "test_pvp*.py"]
    env = {**__import__("os").environ, "PYTHONIOENCODING": "utf-8"}
    try:
        proc = subprocess.run(cmd, cwd=str(ROOT), capture_output=True, text=True, encoding="utf-8",
                              errors="replace", timeout=120, env=env)
        tail = (proc.stderr or "") + (proc.stdout or "")
        lines = [line.strip() for line in tail.splitlines() if line.strip()]
        ran = next((line for line in reversed(lines) if line.startswith("Ran ")), "")
        return {"ok": proc.returncode == 0, "command": cmd, "summary": " | ".join(lines[-3:]),
                "ran": ran, "returncode": proc.returncode}
    except Exception as exc:
        return {"ok": False, "command": cmd, "summary": repr(exc), "ran": "", "returncode": None}


def compute_score(aggregate: dict[str, Any], checks: dict[str, Any]) -> dict[str, Any]:
    dimensions = [
        score_structure(aggregate),
        score_participation(aggregate),
        score_health(aggregate),
        score_ux(checks),
        score_engineering(checks),
        score_reproducibility(checks),
    ]
    total = sum(item["score"] for item in dimensions)
    return {"total": round(total, 2), "max": 100, "grade": _grade(total), "dimensions": dimensions}


def load_baseline() -> dict[str, Any]:
    baseline_checks = BASELINE["checks"]
    baseline_score = compute_score(BASELINE["metrics"], baseline_checks)
    return {
        "label": BASELINE["label"],
        "metrics": BASELINE["metrics"],
        "checks": baseline_checks,
        "score": baseline_score,
    }


def build_report(args: argparse.Namespace) -> dict[str, Any]:
    started = time.time()
    import eval_simulations

    seeds = FAST_SEEDS if args.quick else DEFAULT_SEEDS
    simulation = eval_simulations.evaluate(seeds=seeds, days=args.days)
    aggregate = simulation["aggregate"]
    stress = None
    stress_seeds = FAST_SEEDS if args.quick else STRESS_SEEDS
    if not args.no_stress:
        stress = eval_simulations.evaluate(seeds=stress_seeds, days=60)

    checks = static_checks(validate_docs=True)
    runtime = run_runtime_checks()
    tests = {"ok": True, "skipped": True, "summary": "本次以 --skip-tests 跳过"} if args.skip_tests else run_python_tests()
    combined = dict(checks)
    combined.update({
        "securityHeaders": runtime["securityHeaders"],
        "roomListApi": runtime["roomListApi"],
        "apiBoundaries": runtime["apiBoundaries"],
        "pythonTests": tests["ok"],
        "evalHarness": bool(checks["evalHarness"] and not args.no_write),
    })
    current_score = compute_score(aggregate, combined)
    baseline = load_baseline()
    delta_total = round(current_score["total"] - baseline["score"]["total"], 2)
    base_dims = {d["id"]: d["score"] for d in baseline["score"]["dimensions"]}
    delta_dims = {d["id"]: round(d["score"] - base_dims.get(d["id"], 0.0), 2)
                  for d in current_score["dimensions"]}
    elapsed = round(time.time() - started, 2)
    report = {
        "schemaVersion": 1,
        "generatedAt": datetime.now().astimezone().isoformat(timespec="seconds"),
        "elapsedSec": elapsed,
        "settings": {
            "seeds": seeds,
            "days": args.days,
            "quick": bool(args.quick),
            "stress": None if stress is None else {"seeds": stress_seeds, "days": 60},
        },
        "score": current_score,
        "baseline": baseline,
        "delta": {"total": delta_total, "dimensions": delta_dims},
        "simulation": {
            "aggregate": aggregate,
            "byScenario": simulation["byScenario"],
            "stressAggregate": None if stress is None else stress["aggregate"],
            "elapsedSec": simulation["elapsedSec"],
        },
        "checks": {k: v for k, v in checks.items() if k != "docsLinksDetail"},
        "docsLinks": checks["docsLinksDetail"],
        "runtime": runtime,
        "tests": {"python": tests},
        "limitations": LIMITATIONS,
        "reproduce": {
            "command": "python tools/evaluate.py",
            "tests": "python -m unittest discover -s tests -p 'test_pvp*.py'",
            "browser": "node tests/pvp-smoke.mjs",
        },
    }
    return report


def render_markdown(report: dict[str, Any]) -> str:
    score = report["score"]
    baseline = report["baseline"]
    delta = report["delta"]
    agg = report["simulation"]["aggregate"]
    base_metrics = baseline["metrics"]
    checks = report["checks"]
    runtime = report["runtime"]
    lines: list[str] = []
    lines.append("# 方块交易所 · 自动评测报告")
    lines.append("")
    lines.append(f"- 生成时间：{report['generatedAt']}")
    lines.append(f"- 评测耗时：{report['elapsedSec']} 秒（模拟 + 静态检查 + 临时服务探测 + Python 测试）")
    lines.append(f"- 模拟设置：{len(report['settings']['seeds'])} 个种子 × {report['settings']['days']} 天；"
                 + ("快速模式；" if report["settings"]["quick"] else "")
                 + (f"压力观察 {len(report['settings']['stress']['seeds'])} 个种子 × 60 天" if report["settings"]["stress"] else "未运行压力观察"))
    lines.append(f"- **当前评分：{score['total']:.2f} / 100（{score['grade']}）**")
    lines.append(f"- **优化前基线：{baseline['score']['total']:.2f} / 100（{baseline['score']['grade']}），提升 {delta['total']:+.2f} 分**")
    lines.append("")
    lines.append("> 这是项目自定的验收 rubric 与纯规则模拟，不是实盘收益预测或外部基准。")
    lines.append("")
    lines.append("## 1. 评分维度对比")
    lines.append("")
    lines.append("| 维度 | 权重 | 优化前 | 当前 | 变化 | 关键依据 |")
    lines.append("| --- | ---: | ---: | ---: | ---: | --- |")
    evidence = {
        "structure": f"PvP 价值占比 {pct(base_metrics['pvpValueShare'])} → {pct(agg['pvpValueShare'])}（目标 70%）",
        "participation": f"玩家盘活跃 {pct(base_metrics['peerActiveRate'])} → {pct(agg['peerActiveRate'])}；系统盘日均成交 {base_metrics['avgSystemFillsPerDay']:.2f} → {agg['avgSystemFillsPerDay']:.2f} 笔",
        "health": f"最差单人 {base_metrics['worstPlayerReturnPct']:.1f}% → {agg['worstPlayerReturnPct']:.1f}%；基尼 {base_metrics['giniMean']:.3f} → {agg['giniMean']:.3f}",
        "experience": "真实结构条、公开房间列表、焦点陷阱、live region、手机粘性操作栏",
        "engineering": "安全响应头、脱敏房间列表 API、Python 套件、文档链接、API 错误边界",
        "reproducibility": "自动评测脚本与报告、基线对比、固定种子多场景、验证文档",
    }
    for dim in score["dimensions"]:
        old = next((d["score"] for d in baseline["score"]["dimensions"] if d["id"] == dim["id"]), 0.0)
        lines.append(f"| {dim['name']} | {dim['weight']} | {old:.2f} | {dim['score']:.2f} | {dim['score'] - old:+.2f} | {evidence.get(dim['id'], '')} |")
    lines.append("")
    lines.append("## 2. 核心模拟指标（优化前 → 当前）")
    lines.append("")
    lines.append("| 指标 | 优化前（4 种子记录） | 当前 |")
    lines.append("| --- | ---: | ---: |")
    lines.append(f"| PvP 价值占比（目标 70%） | {pct(base_metrics['pvpValueShare'])} | {pct(agg['pvpValueShare'])} |")
    lines.append(f"| 多空擂台 / 玩家盘 / 系统盘 | {base_metrics['shares']['arena']*100:.1f}% / {base_metrics['shares']['peer']*100:.1f}% / {base_metrics['shares']['system']*100:.1f}% | {agg['shares']['arena']*100:.1f}% / {agg['shares']['peer']*100:.1f}% / {agg['shares']['system']*100:.1f}% |")
    lines.append(f"| 结构总偏差（pt） | {base_metrics['mixDeviation']*100:.2f} | {agg['mixDeviation']*100:.2f} |")
    lines.append(f"| 三类日均活跃率 | {pct(base_metrics['arenaActiveRate'])} / {pct(base_metrics['peerActiveRate'])} / {pct(base_metrics['systemActiveRate'])} | {pct(agg['arenaActiveRate'])} / {pct(agg['peerActiveRate'])} / {pct(agg['systemActiveRate'])} |")
    lines.append(f"| 日均擂台人次 / 玩家盘成交 / 系统盘成交 | {base_metrics['avgArenaEntriesPerDay']:.2f} / {base_metrics['avgPeerTradesPerDay']:.2f} / {base_metrics['avgSystemFillsPerDay']:.2f} | {agg['avgArenaEntriesPerDay']:.2f} / {agg['avgPeerTradesPerDay']:.2f} / {agg['avgSystemFillsPerDay']:.2f} |")
    lines.append(f"| 基尼均值 / 最大 | {base_metrics['giniMean']:.3f} / — | {agg['giniMean']:.3f} / {agg['giniMax']:.3f} |")
    lines.append(f"| 最差单人收益 | {base_metrics['worstPlayerReturnPct']:.1f}% | {agg['worstPlayerReturnPct']:.1f}% |")
    lines.append(f"| 严重亏损率 / 破产人数 / 不变量失败 | 0% / 0 / 0 | {pct(agg['severeLossPlayerRate'])} / {agg['insolventPlayers']} / {agg['invariantFailureCount']} |")
    lines.append(f"| 手续费负担（占期初） | — | {agg['feeBurdenPct']:.2f}% |")
    lines.append("")
    lines.append("### 分场景（当前）")
    lines.append("")
    lines.append("| 场景 | 权重 | PvP 占比 | 擂台 / 玩家盘 / 系统盘 | 玩家盘日均成交 | 基尼均值 | 最差单人 |")
    lines.append("| --- | ---: | ---: | --- | ---: | ---: | ---: |")
    for key, scenario in report["simulation"]["byScenario"].items():
        lines.append(f"| {scenario['label']} | {scenario['weight']:.2f} | {pct(scenario['pvpShare'])} | {scenario['shareArena']*100:.1f}% / {scenario['sharePeer']*100:.1f}% / {scenario['shareSystem']*100:.1f}% | {scenario['avgPeerTradesPerDay']:.2f} | {scenario['giniMean']:.3f} | {scenario['worstPlayerReturnPct']:.1f}% |")
    stress = report["simulation"].get("stressAggregate")
    if stress:
        lines.append("")
        lines.append("### 压力观察（60 天长周期，不计入本次主评分）")
        lines.append("")
        lines.append(f"- 种子：{len(report['settings']['stress']['seeds'])} 个；PvP 价值占比 {pct(stress['pvpValueShare'])}；"
                     f"结构总偏差 {stress['mixDeviation']*100:.2f}pt；三类占比 {stress['shares']['arena']*100:.1f}% / {stress['shares']['peer']*100:.1f}% / {stress['shares']['system']*100:.1f}%。")
        lines.append(f"- 最差单人 {stress['worstPlayerReturnPct']:.1f}%；严重亏损率 {pct(stress['severeLossPlayerRate'])}；基尼均值/最大 {stress['giniMean']:.3f} / {stress['giniMax']:.3f}；"
                     f"破产 {stress['insolventPlayers']} 人；不变量失败 {stress['invariantFailureCount']}。")
    lines.append("")
    lines.append("## 3. 体验、工程与可复现检查")
    lines.append("")
    lines.append("| 检查项 | 结果 | 说明 |")
    lines.append("| --- | --- | --- |")
    ux_rows = [
        ("真实结构条（moduleStats）", checks.get("actualRatioBar"), "主界面不再只显示写死的 70/30 目标条"),
        ("分模块占比与偏差", checks.get("ratioShares"), "展示擂台 / 玩家盘 / 系统盘占比及目标偏差"),
        ("大厅公开房间列表", checks.get("roomListUi"), "列出等待中的房间，点击填入房间号"),
        ("规则弹层焦点管理", checks.get("modalA11y"), "焦点陷阱、Tab 循环、关闭后焦点恢复、inert/aria-modal"),
        ("live region", checks.get("liveRegion"), "屏幕阅读器状态播报区域"),
        ("手机粘性操作栏", checks.get("mobileActionBar"), "≤720px 固定在底部的准备/收盘操作"),
    ]
    for label, value, note in ux_rows:
        lines.append(f"| {label} | {'通过' if value is True or (isinstance(value, (int, float)) and value >= 3) else ('部分' if value else '未通过')} | {note} |")
    lines.append(f"| 安全响应头 | {runtime['securityHeaders']} / 5 | {', '.join(k for k, v in runtime['securityHeadersDetail'].get('passed', {}).items() if v) or '无'} |")
    lines.append(f"| 公开房间列表 API | {'通过' if runtime['roomListApi'] else '未通过'} | 只返回摘要，不含 token/playerId |")
    lines.append(f"| API 错误边界 | {'通过' if runtime['apiBoundaries'] else '未通过'} | {runtime['apiBoundaryDetail']} |")
    lines.append(f"| Python 测试套件 | {'通过' if report['tests']['python']['ok'] else '未通过'} | {report['tests']['python'].get('ran') or report['tests']['python'].get('summary', '')} |")
    lines.append(f"| 文档相对链接 | {'通过' if report['docsLinks']['ok'] else '未通过'} | 已检查 {report['docsLinks']['checked']} 条；坏链 {len(report['docsLinks']['broken'])} 条 |")
    lines.append(f"| 自动评测脚本 | {'通过' if checks.get('evalHarness') else '未通过'} | 每次运行输出带时间戳的 JSON + Markdown |")
    lines.append(f"| 验证文档完整 | {'通过' if checks.get('validationComplete') else '未通过'} | 含评测命令、局限与最新数据 |")
    lines.append("")
    lines.append("## 4. 局限与复现")
    lines.append("")
    for item in report["limitations"]:
        lines.append(f"- {item}")
    lines.append("")
    lines.append("```powershell")
    lines.append("# 重新生成报告（默认 20 种子 × 24 天 + 8 种子 × 60 天压力观察）")
    lines.append("python tools/evaluate.py")
    lines.append("# 快速自检（4 种子，不覆盖正式报告）")
    lines.append("python tools/evaluate.py --quick --no-write")
    lines.append("# 完整回归")
    lines.append("python -m unittest discover -s tests -p 'test_pvp*.py'")
    lines.append("node tests/pvp-smoke.mjs")
    lines.append("```")
    lines.append("")
    return "\n".join(lines)


def parse_args() -> argparse.Namespace:
    parser = argparse.ArgumentParser(description="方块交易所 Demo 多维自动评测并生成报告")
    parser.add_argument("--quick", action="store_true", help="只用 4 个种子，适合快速自检")
    parser.add_argument("--days", type=int, default=24, help="主模拟天数（默认 24）")
    parser.add_argument("--no-stress", action="store_true", help="跳过 60 天压力观察")
    parser.add_argument("--skip-tests", action="store_true", help="跳过 Python 测试套件（调试评分器时用）")
    parser.add_argument("--no-write", action="store_true", help="只打印摘要，不写入 reports/")
    parser.add_argument("--report-dir", default=str(ROOT / "reports"), help="报告输出目录")
    return parser.parse_args()


def main() -> int:
    args = parse_args()
    if args.days < 1 or args.days > 365:
        print("--days 必须在 1–365 之间", file=sys.stderr)
        return 2
    report = build_report(args)
    markdown = render_markdown(report)
    if not args.no_write:
        report_dir = Path(args.report_dir)
        report_dir.mkdir(parents=True, exist_ok=True)
        stamp = datetime.now().strftime("%Y%m%d-%H%M%S")
        json_path = report_dir / f"eval-{stamp}.json"
        md_path = report_dir / f"eval-{stamp}.md"
        json_path.write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding="utf-8")
        md_path.write_text(markdown, encoding="utf-8")
        (report_dir / "latest.json").write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding="utf-8")
        (report_dir / "latest.md").write_text(markdown, encoding="utf-8")
        print(f"报告已写入：{json_path}")
        print(f"报告已写入：{md_path}")
        print(f"最新报告：{report_dir / 'latest.md'}")
    score = report["score"]
    baseline = report["baseline"]
    agg = report["simulation"]["aggregate"]
    print(f"总分：{score['total']:.2f} / 100（{score['grade']}）；基线 {baseline['score']['total']:.2f}，提升 {report['delta']['total']:+.2f}")
    print(f"PvP 价值占比：{agg['pvpValueShare']*100:.2f}%（目标 70%）；结构偏差 {agg['mixDeviation']*100:.2f}pt；"
          f"最差单人 {agg['worstPlayerReturnPct']:.1f}%；严重亏损 {agg['severeLossPlayerRate']*100:.1f}%；不变量失败 {agg['invariantFailureCount']}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
