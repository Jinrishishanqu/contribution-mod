"""方块交易所 · 玩家盘（PvP 房）规则引擎。

纯标准库、与传输层无关；浏览器 Demo 的 HTTP 服务只负责房间与鉴权。
核心配比：玩家多空擂台 40% + 玩家盘限价撮合 30% = 70% 真人博弈；
系统盘今日收盘单、系统行情与自动收盘 = 30% 系统/规则侧内容。
单人调试时房主可补入带“模拟”标记的陪练席，它们遵守同一套规则。
"""

from __future__ import annotations

import math
import random
import secrets
import time
from typing import Any

START_BALANCE = 10000
MAX_PLAYERS = 5
MIN_PLAYERS_AUTO_CLOSE = 2
SYSTEM_FEE_RATE = 0.006
SYSTEM_FEE_PER_MILLE = 6
ARENA_MIN_STAKE = 10
ARENA_MAX_STAKE = 10_000_000
ORDER_MAX_QTY = 100000
PRICE_MIN = 1
PRICE_MAX = 9999
DAILY_LIMIT = 0.10
NEWS_MAGNITUDES = (0.045, 0.055, 0.065, 0.075)
HISTORY_LIMIT = 60
INDEX_LIMIT = 120
PEER_TRADE_LIMIT = 12
NAME_MAX_LENGTH = 12

# 自动席位（模拟陪练 + 托管真人）的参与参数：让三类玩法都保持活跃，
# 同时把系统盘限制在轮换补货与现金兜底，不抢走玩家对玩家的主玩法位置。
BOT_ARENA_STAKE_MIN = 60
BOT_ARENA_STAKE_CHOICES = 81
BOT_PEER_MIN_QTY = 2
BOT_PEER_QTY_CHOICES = 4
BOT_SYSTEM_BUY_QTY = 2
BOT_SYSTEM_EVERY = 3  # (交易日 + 席位序号) 能被 3 整除时做一次系统补货：5 个自动席位时每天平滑轮到 1–2 个

SIMULATED_NAMES = ("红石散户", "麦田守望", "铁砧老周", "深岩常客", "漏斗快运", "附魔学徒", "铜镐阿岚", "像素矿工")
SIMULATED_STYLES = ("均衡派", "擂台派", "挂单派", "逆向派")

PLAYER_COLORS = ("#f3cc66", "#7fd6c2", "#ff9b7a", "#c6a2ff", "#9fd36b")

STOCK_DEFS = (
    {
        "ticker": "ANVL", "name": "铁砧重工", "sector": "矿业", "glyph": "砧",
        "color": "#d9a66c", "initialPrice": 108, "beta": 1.0, "vol": 0.024,
        "desc": "熔炉不停，订单不断。重工业是服务器的骨架。",
    },
    {
        "ticker": "WHEAT", "name": "麦浪农庄", "sector": "农业", "glyph": "麦",
        "color": "#b3d36b", "initialPrice": 72, "beta": 0.8, "vol": 0.019,
        "desc": "小麦、胡萝卜和蜜蜂，养活整座主城。",
    },
    {
        "ticker": "REDS", "name": "红石智造", "sector": "科技", "glyph": "红",
        "color": "#ff786b", "initialPrice": 138, "beta": 1.25, "vol": 0.032,
        "desc": "从比较器到自动农场，科技改变生产效率。",
    },
    {
        "ticker": "BREW", "name": "深岩酒馆", "sector": "酿造", "glyph": "酿",
        "color": "#c08cff", "initialPrice": 92, "beta": 0.9, "vol": 0.022,
        "desc": "药水、蜂蜜与下界疣，冒险者的补给站。",
    },
    {
        "ticker": "HOPS", "name": "漏斗物流", "sector": "流通", "glyph": "漏",
        "color": "#f0c15a", "initialPrice": 114, "beta": 1.0, "vol": 0.025,
        "desc": "箱子、矿车与漏斗，把货物送到每个角落。",
    },
    {
        "ticker": "ENCH", "name": "附魔书坊", "sector": "文教", "glyph": "书",
        "color": "#7ec8e3", "initialPrice": 126, "beta": 0.85, "vol": 0.020,
        "desc": "经验、青金石与附魔书，冒险者出发前的最后一站。",
    },
)

STOCK_ORDER = tuple(defn["ticker"] for defn in STOCK_DEFS)
STOCK_BY_TICKER = {defn["ticker"]: defn for defn in STOCK_DEFS}

NEWS_TEMPLATES = {
    "ANVL": {
        "利好": (
            {"headline": "深板岩矿脉贯通", "body": "主矿道挖到一片富铁矿，铁砧工坊排单到下个游戏日。"},
            {"headline": "全服铁砧更新", "body": "新一批锻造台投入使用，工具订单量明显上升。"},
        ),
        "利空": (
            {"headline": "熔炉检修停摆", "body": "高炉烟道需要重砌，铁砧重工临时减产。"},
            {"headline": "矿车罢工", "body": "矿工抱怨深板岩太硬，原矿到货量下降。"},
        ),
    },
    "WHEAT": {
        "利好": (
            {"headline": "丰收节开镰", "body": "金色麦田连成海，粮仓库存创下本季新高。"},
            {"headline": "蜂箱扩产", "body": "新蜂箱群落户，蜂蜜与作物授粉双丰收。"},
        ),
        "利空": (
            {"headline": "连夜暴雨", "body": "农田积水，小麦和胡萝卜的收成被泡了汤。"},
            {"headline": "贪吃羊群", "body": "羊群冲进菜地，农庄不得不加派围栏。"},
        ),
    },
    "REDS": {
        "利好": (
            {"headline": "自动农场大单", "body": "主城订购整套红石收割机，红石元件供不应求。"},
            {"headline": "红石灯节", "body": "全服点亮红石灯，比较器与中继器销量大增。"},
        ),
        "利空": (
            {"headline": "红石粉尘受潮", "body": "地底仓库进水，一批红石元件只能报废。"},
            {"headline": "高频电路跳闸", "body": "测试中的红石机器烧毁，自动农场交付延期。"},
        ),
    },
    "BREW": {
        "利好": (
            {"headline": "下界远征补给", "body": "远征队整装待发，治疗药水与金苹果被扫货。"},
            {"headline": "酿造配方改良", "body": "新配方让药水更耐放，酒馆订单排起长队。"},
        ),
        "利空": (
            {"headline": "发酵桶串味", "body": "一批药水混入奇怪蘑菇，只能整桶倒掉。"},
            {"headline": "苦力怕炸了仓库", "body": "酒馆后墙被炸开，珍贵材料损失不小。"},
        ),
    },
    "HOPS": {
        "利好": (
            {"headline": "矿车干线开通", "body": "冰道与矿车直连主城，漏斗物流单量走高。"},
            {"headline": "跨服货运节", "body": "各地特产集中调运，箱子与漏斗需求飙升。"},
        ),
        "利空": (
            {"headline": "漏斗卡住绿宝石", "body": "分拣线被杂物堵住，一批货物延误交付。"},
            {"headline": "箱子整理事故", "body": "分类系统抽风，库存盘点被迫停了一天。"},
        ),
    },
    "ENCH": {
        "利好": (
            {"headline": "附魔台灯火通明", "body": "大批玩家涌来附魔，书与青金石一度缺货。"},
            {"headline": "图书馆扩建", "body": "主城图书馆开放新馆，附魔书订单持续增长。"},
        ),
        "利空": (
            {"headline": "附魔书受潮", "body": "雨季湿气太重，一批附魔书字迹模糊。"},
            {"headline": "经验修补断货", "body": "书商排队进货，书坊只能暂停接单。"},
        ),
    },
}


class GameError(Exception):
    """可安全返回给客户端的规则错误。"""

    def __init__(self, code: str, message: str) -> None:
        super().__init__(message)
        self.code = code
        self.message = message


def fee_for(gross: int) -> int:
    if gross <= 0:
        return 0
    return (gross * SYSTEM_FEE_PER_MILLE + 999) // 1000


def _int_value(value: Any, label: str) -> int:
    if isinstance(value, bool) or not isinstance(value, int):
        raise GameError("BAD_INPUT", f"{label}必须是整数")
    return value


def _round2(value: float) -> float:
    return round(float(value), 2)


class Player:
    def __init__(
        self,
        player_id: str,
        name: str,
        token: str,
        seq: int,
        host: bool,
        simulated: bool = False,
        style: str = "",
        autopilot: bool = False,
    ) -> None:
        self.id = player_id
        self.name = name
        self.token = token
        self.seq = seq
        self.host = host
        self.simulated = simulated
        self.style = style
        self.autopilot = autopilot
        self.color = PLAYER_COLORS[(seq - 1) % len(PLAYER_COLORS)]
        self.glyph = name[:1]
        self.cash = START_BALANCE
        self.reserved_cash = 0
        self.holdings: dict[str, dict[str, int]] = {}
        self.reserved_shares: dict[str, int] = {}
        self.arena: dict[str, Any] | None = None
        self.peer_order: dict[str, Any] | None = None
        self.system_order: dict[str, Any] | None = None
        self.ready = False
        self.arena_net = 0
        self.peer_trades = 0
        self.system_trades = 0
        self.realized = 0

    def reset_account(self) -> None:
        self.cash = START_BALANCE
        self.reserved_cash = 0
        self.holdings = {}
        self.reserved_shares = {}
        self.arena = None
        self.peer_order = None
        self.system_order = None
        self.ready = False
        self.arena_net = 0
        self.peer_trades = 0
        self.system_trades = 0
        self.realized = 0


class Game:
    """单个长期房间的完整状态。"""

    def __init__(self, seed: int | None = None) -> None:
        self.players: dict[str, Player] = {}
        self._player_seq = 0
        self._order_seq = 0
        self._trade_seq = 0
        self._init_market(self._normalise_seed(seed))

    @staticmethod
    def _normalise_seed(seed: int | None) -> int:
        if seed is None:
            return secrets.randbelow(2**31 - 1) + 1
        value = _int_value(seed, "种子")
        return abs(value) % (2**31 - 1) or 1

    def _init_market(self, seed: int) -> None:
        self.seed = seed
        self.rng = random.Random(seed)
        # 模拟陪练使用独立随机流，避免它们的下单改变市场随机序列。
        self.sim_rng = random.Random((seed * 7919) ^ 0x51A7E5)
        self.day = 1
        self.news: list[dict[str, Any]] = []
        self.stocks: dict[str, dict[str, Any]] = {}
        self.day_start_prices: dict[str, int] = {}
        for defn in STOCK_DEFS:
            ticker = defn["ticker"]
            price = int(defn["initialPrice"])
            self.stocks[ticker] = {
                "ticker": ticker,
                "name": defn["name"],
                "sector": defn["sector"],
                "glyph": defn["glyph"],
                "color": defn["color"],
                "desc": defn["desc"],
                "price": price,
                "fair": float(price),
                "heat": 50.0,
                "newsImpact": 0.0,
                "lastChangePct": 0.0,
                "history": [{"day": 0, "price": price, "fair": price}],
            }
            self.day_start_prices[ticker] = price
        self.index_history: list[dict[str, float]] = [{"day": 0, "value": 1000.0}]
        self.peer_trades: list[dict[str, Any]] = []
        # 房间累计的三类玩法参与额：用于把“70% 玩家对玩家”从口号变成可核对的数字。
        self.module_stats: dict[str, int] = {
            "days": 0,
            "arenaValue": 0,
            "peerValue": 0,
            "systemValue": 0,
            "arenaEntries": 0,
            "peerTrades": 0,
            "systemFills": 0,
        }
        self.report_seq = 0
        self.last_report: dict[str, Any] | None = None
        self._generate_news()

    def reset(self, actor_id: str, seed: int | None = None) -> None:
        actor = self._ensure_player(actor_id)
        if not actor.host:
            raise GameError("FORBIDDEN", "只有房主可以重开演示")
        self._order_seq = 0
        self._trade_seq = 0
        self.peer_trades = []
        for player in self.players.values():
            player.reset_account()
        self._init_market(self._normalise_seed(seed))
        self._run_simulated_day()

    # ---------- 房间与玩家 ----------

    def add_player(self, name: str, host: bool | None = None) -> Player:
        cleaned = self._clean_name(name)
        for existing in self.players.values():
            if existing.name.lower() == cleaned.lower():
                raise GameError("NAME_TAKEN", "昵称已被占用，请换一个")
        if len(self.players) >= MAX_PLAYERS:
            # 真人有优先权：满座且存在模拟陪练时，自动腾出一个模拟席位。
            removed = False
            for existing in sorted(self.players.values(), key=lambda item: item.seq, reverse=True):
                if existing.simulated:
                    self._remove_simulated_player(existing.id)
                    removed = True
                    break
            if not removed:
                raise GameError("ROOM_FULL", f"房间已满（最多 {MAX_PLAYERS} 位参与者）")
        self._player_seq += 1
        player_id = f"p{self._player_seq}"
        is_host = bool(host) if host is not None else len(self.players) == 0
        player = Player(player_id, cleaned, secrets.token_urlsafe(18), self._player_seq, is_host)
        self.players[player_id] = player
        return player

    def simulated_players(self) -> list[Player]:
        return [player for player in self.players.values() if player.simulated]

    def human_players(self) -> list[Player]:
        return [player for player in self.players.values() if not player.simulated]

    def has_human_players(self) -> bool:
        return any(not player.simulated for player in self.players.values())

    def _auto_close_ready(self) -> bool:
        """自动收盘只统计真人：至少 2 位真人，且所有真人都已准备。"""
        humans = self.human_players()
        return len(humans) >= MIN_PLAYERS_AUTO_CLOSE and all(player.ready for player in humans)

    def _auto_managed_players(self) -> list[Player]:
        """自动执行当日计划的席位：模拟陪练，以及开启“托管我自己”的真人。"""
        return sorted(
            (player for player in self.players.values() if player.simulated or player.autopilot),
            key=lambda item: item.seq,
        )

    def _remove_simulated_player(self, player_id: str) -> None:
        player = self.players.pop(player_id, None)
        if player is not None:
            player.host = False

    def fill_simulated_players(self) -> int:
        """补满空余座位为模拟陪练；每个陪练立即完成当日操作并准备。"""
        added = 0
        while len(self.players) < MAX_PLAYERS:
            taken = {player.name.lower() for player in self.players.values()}
            name = next((candidate for candidate in SIMULATED_NAMES if candidate.lower() not in taken), None)
            if name is None:
                break
            self._player_seq += 1
            seq = self._player_seq
            style = SIMULATED_STYLES[(seq - 2) % len(SIMULATED_STYLES)]
            player = Player(f"p{seq}", name, "", seq, False, simulated=True, style=style)
            self.players[player.id] = player
            added += 1
        if added:
            self._run_simulated_day()
        return added

    def configure_simulated(self, actor_id: str, enabled: Any) -> dict[str, Any]:
        actor = self._ensure_player(actor_id)
        if not actor.host:
            raise GameError("FORBIDDEN", "只有房主可以调整模拟真人席位")
        if not isinstance(enabled, bool):
            raise GameError("BAD_INPUT", "模拟真人开关必须是布尔值")
        if actor.ready:
            raise GameError("READY_LOCKED", "先取消准备（或关闭“托管我自己”），再调整模拟真人席位")
        removed = 0
        added = 0
        if enabled:
            added = self.fill_simulated_players()
        else:
            for bot in list(self.simulated_players()):
                self._remove_simulated_player(bot.id)
                removed += 1
        return {
            "enabled": enabled,
            "added": added,
            "removed": removed,
            "simulatedCount": len(self.simulated_players()),
        }

    def configure_autopilot(self, actor_id: str, enabled: Any) -> dict[str, Any]:
        """开关“托管我自己”：用和模拟陪练相同的策略控制当前真人的席位。"""
        actor = self._ensure_player(actor_id)
        if actor.simulated:
            raise GameError("FORBIDDEN", "模拟陪练无需开启托管")
        if not isinstance(enabled, bool):
            raise GameError("BAD_INPUT", "托管开关必须是布尔值")
        if enabled == actor.autopilot:
            return {
                "enabled": enabled,
                "autopilot": actor.autopilot,
                "ready": actor.ready,
                "triggered": False,
            }
        triggered = False
        if enabled:
            # 收回旧的手动计划，释放冻结；随后按陪练策略重新安排当日。
            actor.ready = False
            self.clear_arena(actor.id)
            self.clear_peer_order(actor.id)
            self.clear_system_order(actor.id)
            actor.autopilot = True
            actor.style = "均衡派"
            self._run_simulated_day(only_player_id=actor.id)
            # 托管会代本人准备；若此时另一位及以上真人都已准备，同样由系统自动收盘。
            if self._auto_close_ready():
                self.close_day(reason="all_ready", closed_by="系统")
                triggered = True
        else:
            # 停止托管并交还手动控制：取消准备，清空今日自动生成的计划与冻结。
            actor.autopilot = False
            actor.style = ""
            actor.ready = False
            self.clear_arena(actor.id)
            self.clear_peer_order(actor.id)
            self.clear_system_order(actor.id)
        return {
            "enabled": enabled,
            "autopilot": actor.autopilot,
            "ready": actor.ready,
            "triggered": triggered,
        }

    def _simulate_bot_day(
        self,
        player: Player,
        sim_index: int,
        sim_count: int,
        peer_focus: str,
        is_peer_seller: bool,
    ) -> None:
        """给单个模拟陪练安排当日操作；与真人共用同一套校验、冻结与手续费。"""
        featured = self.featured_ticker()
        featured_price = int(self.stocks[featured]["price"])
        focus_price = int(self.stocks[peer_focus]["price"])

        # 1) 擂台：默认补入 2 位以上陪练时保证多空两边都有人，方便单人调试。
        try:
            if sim_count >= 2 and sim_index == 0:
                side = "up"
            elif sim_count >= 2 and sim_index == 1:
                side = "down"
            else:
                impact = sum(float(item["impact"]) for item in self.news if item["ticker"] == featured)
                stock = self.stocks[featured]
                edge = (float(stock["fair"]) - featured_price) / max(1.0, float(featured_price))
                signal = impact * 25.0 + edge * 12.0 + (self.sim_rng.random() - 0.5) * 1.2
                if player.style == "逆向派":
                    signal = -signal
                side = "up" if signal >= 0 else "down"
            # 擂台是 PvP 主玩法：自动席位按参数区间下注，并保留至少 500 现金用于挂单/手续费。
            stake = BOT_ARENA_STAKE_MIN + self.sim_rng.randrange(0, BOT_ARENA_STAKE_CHOICES)
            if player.cash >= stake + 500:
                self.set_arena(player.id, side, stake)
        except GameError:
            pass

        # 2) 玩家盘：当天聚焦一只有陪练持仓的股票；卖方挂在现价下方 1，
        #    买方挂在现价上方 1–2，收盘统一撮合时形成真人玩家盘的可成交价差。
        peer_done = False
        if is_peer_seller:
            available = self.available_shares(player, peer_focus)
            if available >= 1:
                qty = min(available, BOT_PEER_MIN_QTY + self.sim_rng.randrange(0, BOT_PEER_QTY_CHOICES))
                limit = max(PRICE_MIN, focus_price - 1)
                try:
                    self.place_peer_order(player.id, "sell", peer_focus, qty, limit)
                    peer_done = True
                except GameError:
                    pass
        else:
            limit = min(PRICE_MAX, focus_price + 1 + self.sim_rng.randrange(0, 2))
            affordable = player.cash // limit
            if affordable >= 1:
                qty = min(affordable, BOT_PEER_MIN_QTY + self.sim_rng.randrange(0, BOT_PEER_QTY_CHOICES))
                try:
                    self.place_peer_order(player.id, "buy", peer_focus, qty, limit)
                    peer_done = True
                except GameError:
                    pass
        if not peer_done:
            for ticker in STOCK_ORDER:
                available = self.available_shares(player, ticker)
                if available < 1:
                    continue
                limit = max(PRICE_MIN, int(self.stocks[ticker]["price"]) - 1)
                qty = min(available, BOT_PEER_MIN_QTY + self.sim_rng.randrange(0, BOT_PEER_QTY_CHOICES))
                try:
                    self.place_peer_order(player.id, "sell", ticker, qty, limit)
                    peer_done = True
                    break
                except GameError:
                    continue

        # 3) 系统盘：只做轮换补货与现金兜底，不再是每个席位每日必买的主战场。
        #    每 3 个自动席位轮换约 1–2 位各补 2 股擂台股，给玩家盘提供可流通的底仓；
        #    现金偏少时优先通过系统盘卖出回笼。所有成交仍计入自己的现金与持仓。
        held_tickers = [ticker for ticker in STOCK_ORDER if self.available_shares(player, ticker) > 0]
        system_done = False
        if player.cash < 2400 and held_tickers:
            ticker = featured if self.available_shares(player, featured) > 0 else held_tickers[0]
            qty = min(self.available_shares(player, ticker), 1 + self.sim_rng.randrange(0, 2))
            try:
                self.place_system_order(player.id, "sell", ticker, qty)
                system_done = True
            except GameError:
                pass
        if not system_done and (self.day + sim_index) % BOT_SYSTEM_EVERY == 0:
            worst = math.ceil(featured_price * (1.0 + DAILY_LIMIT))
            unit = worst + fee_for(worst)
            affordable = player.cash // unit
            if affordable >= 1:
                qty = min(affordable, BOT_SYSTEM_BUY_QTY)
                try:
                    self.place_system_order(player.id, "buy", featured, qty)
                    system_done = True
                except GameError:
                    pass
        if not system_done and not peer_done and held_tickers:
            # 没能在玩家盘挂出委托时才回落到系统盘卖出，避免系统盘变成日常主通道。
            ticker = held_tickers[0]
            qty = min(self.available_shares(player, ticker), 1 + self.sim_rng.randrange(0, 2))
            try:
                self.place_system_order(player.id, "sell", ticker, qty)
            except GameError:
                pass
        player.ready = True

    def _run_simulated_day(self, only_player_id: str | None = None) -> None:
        bots = self._auto_managed_players()
        if not bots:
            return
        featured = self.featured_ticker()
        start = STOCK_ORDER.index(featured)
        rotated = STOCK_ORDER[start:] + STOCK_ORDER[:start]
        # 选一只有陪练可卖持仓的股票作为今日玩家盘焦点；没有持仓时全员先挂买单。
        peer_focus = next(
            (ticker for ticker in rotated if any(self.available_shares(bot, ticker) >= 1 for bot in bots)),
            featured,
        )
        holders = [bot for bot in bots if self.available_shares(bot, peer_focus) >= 1]
        seller_count = min(len(holders), max(1, len(bots) // 2)) if len(bots) >= 2 else len(holders)
        seller_ids = {bot.id for bot in holders[:seller_count]}
        for index, bot in enumerate(bots):
            if only_player_id is not None and bot.id != only_player_id:
                continue
            if bot.ready:
                # 当日已经安排好（例如中途补入新陪练时，老陪练不重复操作）。
                continue
            # 托管真人走与陪练相同的内部下单路径；规划期间暂时绕过手动操作锁，
            # 规划完成后恢复 autopilot 标记（仍保持 isSimulated=False）。
            was_autopilot = bot.autopilot
            if was_autopilot:
                bot.autopilot = False
            try:
                self._simulate_bot_day(bot, index, len(bots), peer_focus, bot.id in seller_ids)
            finally:
                if was_autopilot:
                    bot.autopilot = True

    @staticmethod
    def _clean_name(name: Any) -> str:
        if not isinstance(name, str):
            raise GameError("BAD_NAME", "请输入昵称")
        cleaned = " ".join(name.strip().split())
        if not cleaned:
            raise GameError("BAD_NAME", "请输入昵称（1–12 个字符）")
        if len(cleaned) > NAME_MAX_LENGTH:
            raise GameError("BAD_NAME", f"昵称最多 {NAME_MAX_LENGTH} 个字符")
        if any(ord(ch) < 32 for ch in cleaned):
            raise GameError("BAD_NAME", "昵称包含不可用字符")
        return cleaned

    def authenticate(self, player_id: str, token: str) -> Player:
        player = self.players.get(player_id)
        if (
            player is None
            or player.simulated
            or not player.token
            or not isinstance(token, str)
            or not secrets.compare_digest(player.token, token)
        ):
            raise GameError("UNAUTHORIZED", "房间身份已失效，请重新加入")
        return player

    def _ensure_player(self, player_id: str) -> Player:
        player = self.players.get(player_id)
        if player is None:
            raise GameError("PLAYER_NOT_FOUND", "玩家不存在")
        return player

    def _editable(self, player_id: str) -> Player:
        player = self._ensure_player(player_id)
        if player.autopilot:
            raise GameError("AUTOPILOT_LOCKED", "你已开启“托管我自己”；先关闭托管，才能手动操作")
        if player.ready:
            raise GameError("READY_LOCKED", "你已准备就绪；先取消准备，才能修改今日操作")
        return player

    def featured_ticker(self) -> str:
        return STOCK_ORDER[(self.day - 1) % len(STOCK_ORDER)]

    # ---------- 市场与快讯 ----------

    def _generate_news(self) -> None:
        tickers = self.rng.sample(STOCK_ORDER, 2)
        items: list[dict[str, Any]] = []
        for ticker in tickers:
            direction = "利好" if self.rng.random() < 0.5 else "利空"
            magnitude = self.rng.choice(NEWS_MAGNITUDES)
            template = self.rng.choice(NEWS_TEMPLATES[ticker][direction])
            impact = magnitude if direction == "利好" else -magnitude
            defn = STOCK_BY_TICKER[ticker]
            items.append({
                "ticker": ticker,
                "name": defn["name"],
                "glyph": defn["glyph"],
                "color": defn["color"],
                "direction": direction,
                "impact": impact,
                "impactPct": round(impact * 100, 2),
                "headline": template["headline"],
                "body": template["body"],
            })
        self.news = items

    def _compute_closes(self) -> dict[str, dict[str, Any]]:
        impacts = {ticker: 0.0 for ticker in STOCK_ORDER}
        for item in self.news:
            impacts[item["ticker"]] += float(item["impact"])
        closes: dict[str, dict[str, Any]] = {}
        for defn in STOCK_DEFS:
            ticker = defn["ticker"]
            stock = self.stocks[ticker]
            heat = 50.0 + (float(stock["heat"]) - 50.0) * 0.72 + self.rng.gauss(0, 5.0)
            heat = max(20.0, min(82.0, heat))
            base = float(defn["initialPrice"])
            fair_new = base * (1.0 + (heat - 50.0) * 0.006 + impacts[ticker])
            fair_new = max(base * 0.45, min(base * 2.2, fair_new))
            prev_price = int(stock["price"])
            prev_fair = float(stock["fair"])
            noise = self.rng.gauss(0, float(defn["vol"]))
            raw = prev_price + 0.45 * (fair_new - prev_price) + 0.45 * (fair_new - prev_fair) + fair_new * noise
            min_price = max(5, math.ceil(prev_price * (1.0 - DAILY_LIMIT)))
            max_price = max(min_price, int(prev_price * (1.0 + DAILY_LIMIT) + 1e-9))
            price = int(round(raw))
            price = max(min_price, min(max_price, price))
            closes[ticker] = {
                "price": price,
                "fair": round(fair_new, 1),
                "heat": round(heat, 1),
                "newsImpact": round(impacts[ticker], 4),
            }
        return closes

    def _index_value(self) -> float:
        total = 0.0
        for defn in STOCK_DEFS:
            price = float(self.stocks[defn["ticker"]]["price"])
            total += price / float(defn["initialPrice"])
        return round(total / len(STOCK_DEFS) * 1000.0, 1)

    # ---------- 今日操作 ----------

    def set_arena(self, player_id: str, side: Any, stake: Any) -> None:
        player = self._editable(player_id)
        if side not in ("up", "down"):
            raise GameError("BAD_INPUT", "请选择看涨或看跌")
        stake_value = _int_value(stake, "下注额")
        if stake_value < ARENA_MIN_STAKE or stake_value > ARENA_MAX_STAKE:
            raise GameError("BAD_INPUT", f"下注额必须在 {ARENA_MIN_STAKE}–{ARENA_MAX_STAKE} 贡献值之间")
        old_stake = int(player.arena["stake"]) if player.arena else 0
        if stake_value > player.cash + old_stake:
            raise GameError("INSUFFICIENT_CASH", "可用贡献值不足，无法下注")
        if old_stake:
            player.cash += old_stake
            player.reserved_cash -= old_stake
            player.arena = None
        player.cash -= stake_value
        player.reserved_cash += stake_value
        player.arena = {"side": side, "stake": stake_value}

    def clear_arena(self, player_id: str) -> None:
        player = self._editable(player_id)
        if not player.arena:
            return
        stake = int(player.arena["stake"])
        player.cash += stake
        player.reserved_cash -= stake
        player.arena = None

    def place_peer_order(self, player_id: str, side: Any, ticker: Any, qty: Any, price: Any) -> None:
        player = self._editable(player_id)
        if player.peer_order:
            raise GameError("ORDER_EXISTS", "你已有一张玩家盘委托，请先撤单再挂新单")
        if side not in ("buy", "sell"):
            raise GameError("BAD_INPUT", "请选择买入或卖出")
        if ticker not in STOCK_BY_TICKER:
            raise GameError("BAD_TICKER", "未知股票")
        qty_value = _int_value(qty, "数量")
        price_value = _int_value(price, "限价")
        if qty_value < 1 or qty_value > ORDER_MAX_QTY:
            raise GameError("BAD_INPUT", f"数量必须在 1–{ORDER_MAX_QTY} 之间")
        if price_value < PRICE_MIN or price_value > PRICE_MAX:
            raise GameError("BAD_INPUT", f"限价必须在 {PRICE_MIN}–{PRICE_MAX} 贡献值之间")
        if side == "buy":
            reserve = qty_value * price_value
            if reserve > player.cash:
                raise GameError("INSUFFICIENT_CASH", "可用贡献值不足以冻结这笔玩家盘买单")
            player.cash -= reserve
            player.reserved_cash += reserve
        else:
            available = self.available_shares(player, ticker)
            if qty_value > available:
                raise GameError("INSUFFICIENT_SHARES", f"可卖持股不足，当前可卖 {available} 股")
            player.reserved_shares[ticker] = player.reserved_shares.get(ticker, 0) + qty_value
            reserve = 0
        self._order_seq += 1
        player.peer_order = {
            "side": side,
            "ticker": ticker,
            "qty": qty_value,
            "price": price_value,
            "reserve": reserve,
            "seq": self._order_seq,
        }

    def clear_peer_order(self, player_id: str) -> None:
        player = self._editable(player_id)
        order = player.peer_order
        if not order:
            return
        if order["side"] == "buy":
            reserve = int(order["reserve"])
            player.cash += reserve
            player.reserved_cash -= reserve
        else:
            ticker = order["ticker"]
            left = player.reserved_shares.get(ticker, 0) - int(order["qty"])
            if left > 0:
                player.reserved_shares[ticker] = left
            else:
                player.reserved_shares.pop(ticker, None)
        player.peer_order = None

    def place_system_order(self, player_id: str, side: Any, ticker: Any, qty: Any) -> None:
        player = self._editable(player_id)
        if player.system_order:
            raise GameError("ORDER_EXISTS", "你已有一张系统盘今日单，请先撤单再提交新单")
        if side not in ("buy", "sell"):
            raise GameError("BAD_INPUT", "请选择买入或卖出")
        if ticker not in STOCK_BY_TICKER:
            raise GameError("BAD_TICKER", "未知股票")
        qty_value = _int_value(qty, "数量")
        if qty_value < 1 or qty_value > ORDER_MAX_QTY:
            raise GameError("BAD_INPUT", f"数量必须在 1–{ORDER_MAX_QTY} 之间")
        if side == "buy":
            prev_price = int(self.stocks[ticker]["price"])
            worst_price = math.ceil(prev_price * (1.0 + DAILY_LIMIT))
            worst_gross = qty_value * worst_price
            reserve = worst_gross + fee_for(worst_gross)
            if reserve > player.cash:
                raise GameError("INSUFFICIENT_CASH", "可用贡献值不足以冻结这笔系统盘买单")
            player.cash -= reserve
            player.reserved_cash += reserve
        else:
            available = self.available_shares(player, ticker)
            if qty_value > available:
                raise GameError("INSUFFICIENT_SHARES", f"可卖持股不足，当前可卖 {available} 股")
            player.reserved_shares[ticker] = player.reserved_shares.get(ticker, 0) + qty_value
            reserve = 0
        player.system_order = {
            "side": side,
            "ticker": ticker,
            "qty": qty_value,
            "reserve": reserve,
        }

    def clear_system_order(self, player_id: str) -> None:
        player = self._editable(player_id)
        order = player.system_order
        if not order:
            return
        if order["side"] == "buy":
            reserve = int(order["reserve"])
            player.cash += reserve
            player.reserved_cash -= reserve
        else:
            ticker = order["ticker"]
            left = player.reserved_shares.get(ticker, 0) - int(order["qty"])
            if left > 0:
                player.reserved_shares[ticker] = left
            else:
                player.reserved_shares.pop(ticker, None)
        player.system_order = None

    def available_shares(self, player: Player, ticker: str) -> int:
        holding = player.holdings.get(ticker)
        qty = int(holding["qty"]) if holding else 0
        return max(0, qty - int(player.reserved_shares.get(ticker, 0)))

    def set_ready(self, player_id: str, ready: Any) -> bool:
        """切换准备状态；返回是否触发了“全员就绪 → 系统自动收盘”。"""
        player = self._ensure_player(player_id)
        if not isinstance(ready, bool):
            raise GameError("BAD_INPUT", "准备状态必须是布尔值")
        if player.autopilot:
            raise GameError("AUTOPILOT_LOCKED", "已开启“托管我自己”，关闭托管后才能手动准备或取消准备")
        if not ready:
            player.ready = False
            return False
        player.ready = True
        if self._auto_close_ready():
            self.close_day(reason="all_ready", closed_by="系统")
            return True
        return False

    # ---------- 收盘结算 ----------

    def _match_peer_orders(self) -> tuple[list[dict[str, Any]], int]:
        """价格优先、时间优先的 P2P 批次撮合；成交价 = 双方限价中点（向下取整）。"""
        working: list[dict[str, Any]] = []
        for player in self.players.values():
            if player.peer_order:
                order = dict(player.peer_order)
                order["owner"] = player
                order["rem"] = int(order["qty"])
                working.append(order)
        # 先按股票分组，组内再做价格优先、时间优先，避免不同股票的单据互相撮合。
        buys = sorted([o for o in working if o["side"] == "buy"], key=lambda o: (o["ticker"], -o["price"], o["seq"]))
        sells = sorted([o for o in working if o["side"] == "sell"], key=lambda o: (o["ticker"], o["price"], o["seq"]))
        trades: list[dict[str, Any]] = []
        bi = 0
        si = 0
        while bi < len(buys) and si < len(sells):
            buy = buys[bi]
            sell = sells[si]
            if buy["ticker"] != sell["ticker"]:
                if buy["ticker"] < sell["ticker"]:
                    bi += 1
                else:
                    si += 1
                continue
            if buy["rem"] <= 0:
                bi += 1
                continue
            if sell["rem"] <= 0:
                si += 1
                continue
            if buy["price"] < sell["price"]:
                # 同一股票里最高买价已低于最低卖价，本股票剩余单据都不可能成交。
                dead_ticker = buy["ticker"]
                while bi < len(buys) and buys[bi]["ticker"] == dead_ticker:
                    bi += 1
                while si < len(sells) and sells[si]["ticker"] == dead_ticker:
                    si += 1
                continue
            qty = min(int(buy["rem"]), int(sell["rem"]))
            trade_price = (int(buy["price"]) + int(sell["price"])) // 2
            buyer: Player = buy["owner"]
            seller: Player = sell["owner"]
            ticker = buy["ticker"]

            # 买方：解冻按限价冻结的资金；限价高于成交价的差额退回可用余额。
            limit_price = int(buy["price"])
            buyer.reserved_cash -= limit_price * qty
            buyer.cash += (limit_price - trade_price) * qty
            holding = buyer.holdings.setdefault(ticker, {"qty": 0, "cost": 0})
            holding["qty"] += qty
            holding["cost"] += trade_price * qty

            # 卖方：交付已冻结股份，按成交价收款并结转成本。
            seller.reserved_shares[ticker] -= qty
            if seller.reserved_shares[ticker] == 0:
                seller.reserved_shares.pop(ticker, None)
            sold = seller.holdings[ticker]
            old_qty = int(sold["qty"])
            old_cost = int(sold["cost"])
            cost_removed = old_cost if qty == old_qty else int(round(old_cost * qty / old_qty))
            cost_removed = max(0, min(old_cost, cost_removed))
            sold["qty"] = old_qty - qty
            sold["cost"] = old_cost - cost_removed
            if sold["qty"] == 0:
                sold["cost"] = 0
                seller.holdings.pop(ticker, None)
            seller.cash += trade_price * qty
            seller.realized += trade_price * qty - cost_removed
            buyer.peer_trades += 1
            seller.peer_trades += 1

            self._trade_seq += 1
            trade = {
                "seq": self._trade_seq,
                "day": self.day,
                "ticker": ticker,
                "name": STOCK_BY_TICKER[ticker]["name"],
                "qty": qty,
                "price": trade_price,
                "fee": 0,
                "buyerId": buyer.id,
                "buyerName": buyer.name,
                "sellerId": seller.id,
                "sellerName": seller.name,
                "buyerSimulated": buyer.simulated,
                "sellerSimulated": seller.simulated,
                "buyerAutopilot": buyer.autopilot,
                "sellerAutopilot": seller.autopilot,
            }
            trades.append(trade)
            self.peer_trades.append(trade)
            buy["rem"] -= qty
            sell["rem"] -= qty
            if buy["rem"] == 0:
                bi += 1
            if sell["rem"] == 0:
                si += 1

        # 当日未成交部分全部失效，释放剩余冻结。
        expired = 0
        for player in self.players.values():
            order = player.peer_order
            if not order:
                continue
            matched_qty = int(order["qty"])
            for work in working:
                if work["owner"] is player:
                    matched_qty = int(work["qty"]) - int(work["rem"])
                    break
            left = int(order["qty"]) - matched_qty
            if left > 0:
                expired += 1
                if order["side"] == "buy":
                    release = left * int(order["price"])
                    player.cash += release
                    player.reserved_cash -= release
                else:
                    ticker = order["ticker"]
                    remaining_reserved = player.reserved_shares.get(ticker, 0) - left
                    if remaining_reserved > 0:
                        player.reserved_shares[ticker] = remaining_reserved
                    else:
                        player.reserved_shares.pop(ticker, None)
            player.peer_order = None
        if len(self.peer_trades) > PEER_TRADE_LIMIT:
            self.peer_trades = self.peer_trades[-PEER_TRADE_LIMIT:]
        return trades, expired

    def _settle_system_orders(self, closes: dict[str, dict[str, Any]]) -> list[dict[str, Any]]:
        fills: list[dict[str, Any]] = []
        for player in self.players.values():
            order = player.system_order
            if not order:
                continue
            ticker = order["ticker"]
            qty = int(order["qty"])
            price = int(closes[ticker]["price"])
            gross = price * qty
            fee = fee_for(gross)
            if order["side"] == "buy":
                reserve = int(order["reserve"])
                total = gross + fee
                refund = reserve - total
                if refund < 0:
                    raise GameError("INTERNAL", "系统盘冻结不足，已中止结算")
                player.reserved_cash -= reserve
                player.cash += refund
                holding = player.holdings.setdefault(ticker, {"qty": 0, "cost": 0})
                holding["qty"] += qty
                holding["cost"] += total
                player.system_trades += 1
                fills.append({
                    "playerId": player.id,
                    "name": player.name,
                    "simulated": player.simulated,
                    "autopilot": player.autopilot,
                    "side": "buy",
                    "ticker": ticker,
                    "nameText": STOCK_BY_TICKER[ticker]["name"],
                    "qty": qty,
                    "price": price,
                    "gross": gross,
                    "fee": fee,
                    "net": -total,
                    "refund": refund,
                })
            else:
                sold = player.holdings[ticker]
                old_qty = int(sold["qty"])
                old_cost = int(sold["cost"])
                cost_removed = old_cost if qty == old_qty else int(round(old_cost * qty / old_qty))
                cost_removed = max(0, min(old_cost, cost_removed))
                sold["qty"] = old_qty - qty
                sold["cost"] = old_cost - cost_removed
                if sold["qty"] == 0:
                    sold["cost"] = 0
                    player.holdings.pop(ticker, None)
                reserved = player.reserved_shares.get(ticker, 0) - qty
                if reserved > 0:
                    player.reserved_shares[ticker] = reserved
                else:
                    player.reserved_shares.pop(ticker, None)
                proceeds = gross - fee
                player.cash += proceeds
                player.realized += proceeds - cost_removed
                player.system_trades += 1
                fills.append({
                    "playerId": player.id,
                    "name": player.name,
                    "simulated": player.simulated,
                    "autopilot": player.autopilot,
                    "side": "sell",
                    "ticker": ticker,
                    "nameText": STOCK_BY_TICKER[ticker]["name"],
                    "qty": qty,
                    "price": price,
                    "gross": gross,
                    "fee": fee,
                    "net": proceeds,
                })
            player.system_order = None
        return fills

    def _settle_arena(self, closes: dict[str, dict[str, Any]]) -> dict[str, Any]:
        featured = self.featured_ticker()
        defn = STOCK_BY_TICKER[featured]
        prev_price = int(self.day_start_prices[featured])
        close_price = int(closes[featured]["price"])
        if close_price > prev_price:
            outcome = "up"
        elif close_price < prev_price:
            outcome = "down"
        else:
            outcome = "tie"
        outcome_label = {"up": "涨", "down": "跌", "tie": "平"}[outcome]
        entries: list[dict[str, Any]] = []
        for player in self.players.values():
            if player.arena:
                entries.append({
                    "player": player,
                    "side": player.arena["side"],
                    "stake": int(player.arena["stake"]),
                })
        up_pool = sum(e["stake"] for e in entries if e["side"] == "up")
        down_pool = sum(e["stake"] for e in entries if e["side"] == "down")
        pool = up_pool + down_pool
        result: dict[str, Any] = {
            "day": self.day,
            "ticker": featured,
            "name": defn["name"],
            "glyph": defn["glyph"],
            "color": defn["color"],
            "prevPrice": prev_price,
            "closePrice": close_price,
            "outcome": outcome,
            "outcomeLabel": outcome_label,
            "pool": pool,
            "upPool": up_pool,
            "downPool": down_pool,
            "winners": [],
            "losers": [],
            "refunds": [],
            "refunded": False,
            "note": "",
        }
        winning_side = outcome if outcome in ("up", "down") else None
        can_pay = (
            pool > 0
            and winning_side is not None
            and up_pool > 0
            and down_pool > 0
        )
        if not entries:
            result["note"] = "本日无人下注"
            return result
        if not can_pay:
            for entry in entries:
                player: Player = entry["player"]
                stake = entry["stake"]
                player.reserved_cash -= stake
                player.cash += stake
                player.arena = None
                result["refunds"].append({
                    "playerId": player.id,
                    "name": player.name,
                    "simulated": player.simulated,
                    "autopilot": player.autopilot,
                    "side": entry["side"],
                    "stake": stake,
                    "payout": stake,
                    "net": 0,
                })
            result["refunded"] = True
            if outcome == "tie":
                result["note"] = "收盘价与期初价持平，全额退回"
            else:
                result["note"] = "只有单边下注，没有对手方，全额退回"
            return result

        winners_raw = [e for e in entries if e["side"] == winning_side]
        losers_raw = [e for e in entries if e["side"] != winning_side]
        win_pool = sum(e["stake"] for e in winners_raw)
        payout_map: dict[str, int] = {}
        allocated = 0
        for entry in winners_raw:
            payout = (pool * entry["stake"]) // win_pool
            payout_map[entry["player"].id] = payout
            allocated += payout
        remainder = pool - allocated
        # 余数按“下注额大者优先、其次先入场者优先”逐枚补足，保证赢家总派彩恰好等于总奖池。
        ordered_winners = sorted(winners_raw, key=lambda e: (-e["stake"], e["player"].seq))
        for entry in ordered_winners[:remainder]:
            payout_map[entry["player"].id] += 1

        for entry in winners_raw:
            player = entry["player"]
            stake = entry["stake"]
            payout = payout_map[player.id]
            net = payout - stake
            player.reserved_cash -= stake
            player.cash += payout
            player.arena_net += net
            player.arena = None
            result["winners"].append({
                "playerId": player.id,
                "name": player.name,
                "simulated": player.simulated,
                "autopilot": player.autopilot,
                "side": entry["side"],
                "stake": stake,
                "payout": payout,
                "net": net,
            })
        for entry in losers_raw:
            player = entry["player"]
            stake = entry["stake"]
            player.reserved_cash -= stake
            player.arena = None
            player.arena_net -= stake
            result["losers"].append({
                "playerId": player.id,
                "name": player.name,
                "simulated": player.simulated,
                "autopilot": player.autopilot,
                "side": entry["side"],
                "stake": stake,
                "payout": 0,
                "net": -stake,
            })
        result["note"] = f"{outcome_label}方胜，赢家按比例分走总奖池 {pool} 贡献值（零和）"
        return result

    def close_day(self, reason: str = "manual", closed_by: str = "") -> dict[str, Any]:
        """结算整个交易日，并进入下一日。"""
        if not self.players:
            raise GameError("NO_PLAYERS", "房间里还没有玩家")
        closed_day = self.day
        featured = self.featured_ticker()
        old_prices = dict(self.day_start_prices)
        closes = self._compute_closes()

        trades, expired = self._match_peer_orders()
        system_fills = self._settle_system_orders(closes)
        arena = self._settle_arena(closes)

        for defn in STOCK_DEFS:
            ticker = defn["ticker"]
            stock = self.stocks[ticker]
            close = closes[ticker]
            prev_price = int(old_prices[ticker])
            new_price = int(close["price"])
            stock["price"] = new_price
            stock["fair"] = float(close["fair"])
            stock["heat"] = float(close["heat"])
            stock["newsImpact"] = float(close["newsImpact"])
            stock["lastChangePct"] = round((new_price - prev_price) / prev_price * 100.0, 2) if prev_price else 0.0
            stock["history"].append({"day": closed_day, "price": new_price, "fair": close["fair"]})
            if len(stock["history"]) > HISTORY_LIMIT:
                stock["history"] = stock["history"][-HISTORY_LIMIT:]

        index_value = self._index_value()
        self.index_history.append({"day": closed_day, "value": index_value})
        if len(self.index_history) > INDEX_LIMIT:
            self.index_history = self.index_history[-INDEX_LIMIT:]

        # 累计房间内的玩法参与额：擂台按当日奖池（双边下注总额，含单边/平局退款日），
        # 玩家盘按成交价×股数，系统盘按成交总额（手续费前）。只做统计，不改动任何账户。
        self.module_stats["days"] += 1
        self.module_stats["arenaValue"] += int(arena.get("pool", 0))
        self.module_stats["peerValue"] += sum(int(trade["qty"]) * int(trade["price"]) for trade in trades)
        self.module_stats["systemValue"] += sum(int(fill["gross"]) for fill in system_fills)
        self.module_stats["arenaEntries"] += (
            len(arena["winners"]) + len(arena["losers"]) + len(arena["refunds"])
        )
        self.module_stats["peerTrades"] += len(trades)
        self.module_stats["systemFills"] += len(system_fills)

        closes_view = {}
        for defn in STOCK_DEFS:
            ticker = defn["ticker"]
            prev_price = int(old_prices[ticker])
            new_price = int(closes[ticker]["price"])
            closes_view[ticker] = {
                "ticker": ticker,
                "name": defn["name"],
                "prevPrice": prev_price,
                "closePrice": new_price,
                "changePct": round((new_price - prev_price) / prev_price * 100.0, 2) if prev_price else 0.0,
                "fair": closes[ticker]["fair"],
            }

        self.report_seq += 1
        self.last_report = {
            "seq": self.report_seq,
            "day": closed_day,
            "reason": reason,
            "closedBy": closed_by,
            "featured": featured,
            "closes": closes_view,
            "arena": arena,
            "peerTrades": trades,
            "peerExpired": expired,
            "systemFills": system_fills,
            "index": {
                "value": index_value,
                "changePct": round(
                    (index_value - self.index_history[-2]["value"]) / self.index_history[-2]["value"] * 100.0, 2
                ) if len(self.index_history) >= 2 and self.index_history[-2]["value"] else 0.0,
            },
        }

        self.day = closed_day + 1
        self.news = []
        self._generate_news()
        self.day_start_prices = {defn["ticker"]: int(self.stocks[defn["ticker"]]["price"]) for defn in STOCK_DEFS}
        for player in self.players.values():
            player.ready = False
            player.arena = None
            player.peer_order = None
            player.system_order = None
        if self.has_human_players():
            self._run_simulated_day()
        return self.last_report

    def force_close(self, actor_id: str) -> dict[str, Any]:
        actor = self._ensure_player(actor_id)
        if not actor.host:
            raise GameError("FORBIDDEN", "只有房主可以立即收盘")
        return self.close_day(reason="host_force", closed_by=actor.name)

    def handoff_host(self, actor_id: str) -> None:
        """离开房间时，房主把主持权交给最早加入的下一位真人。"""
        actor = self._ensure_player(actor_id)
        if not actor.host:
            return
        for player in sorted(self.players.values(), key=lambda item: item.seq):
            if player.id != actor.id and not player.simulated:
                actor.host = False
                player.host = True
                return
        actor.host = False

    def leave(self, player_id: str) -> bool:
        """离开房间：撤掉当日三类操作并释放冻结、移出席位、交接房主。

        返回是否因剩余真人全部准备而触发了系统自动收盘。最后一位真人离开后
        `players` 为空，由 HTTP 层负责把空房间从房间表中移除。
        """
        player = self._ensure_player(player_id)
        player.ready = False
        player.autopilot = False
        player.style = ""
        self.clear_arena(player_id)
        self.clear_peer_order(player_id)
        self.clear_system_order(player_id)
        self.handoff_host(player_id)
        del self.players[player_id]
        if not self.has_human_players():
            return False
        if self._auto_close_ready():
            self.close_day(reason="all_ready", closed_by="系统")
            return True
        return False

    # ---------- 视图 ----------

    def _holdings_value(self, player: Player) -> int:
        total = 0
        for ticker, holding in player.holdings.items():
            total += int(holding["qty"]) * int(self.stocks[ticker]["price"])
        return total

    def _equity(self, player: Player) -> int:
        return int(player.cash) + int(player.reserved_cash) + self._holdings_value(player)

    def _public_player(self, player: Player, rank: int) -> dict[str, Any]:
        equity = self._equity(player)
        positions = {
            ticker: int(holding["qty"])
            for ticker, holding in player.holdings.items()
            if int(holding["qty"]) > 0
        }
        return {
            "id": player.id,
            "name": player.name,
            "glyph": player.glyph,
            "color": player.color,
            "isHost": player.host,
            "isSimulated": player.simulated,
            "autopilot": player.autopilot,
            "style": player.style,
            "ready": player.ready,
            "equity": equity,
            "returnPct": round((equity - START_BALANCE) / START_BALANCE * 100.0, 2),
            "rank": rank,
            "positions": positions,
            "arena": dict(player.arena) if player.arena else None,
            "arenaNet": player.arena_net,
            "peerTrades": player.peer_trades,
            "systemTrades": player.system_trades,
        }

    def public_players(self) -> list[dict[str, Any]]:
        ordered = sorted(self.players.values(), key=lambda p: (-self._equity(p), p.seq))
        return [self._public_player(p, index + 1) for index, p in enumerate(ordered)]

    def _me_view(self, player: Player, rank: int) -> dict[str, Any]:
        equity = self._equity(player)
        holdings = []
        for defn in STOCK_DEFS:
            ticker = defn["ticker"]
            holding = player.holdings.get(ticker)
            if not holding or int(holding["qty"]) <= 0:
                continue
            qty = int(holding["qty"])
            cost = int(holding["cost"])
            price = int(self.stocks[ticker]["price"])
            value = qty * price
            holdings.append({
                "ticker": ticker,
                "name": defn["name"],
                "glyph": defn["glyph"],
                "color": defn["color"],
                "qty": qty,
                "availableQty": self.available_shares(player, ticker),
                "avgCost": round(cost / qty, 2) if qty else 0.0,
                "cost": cost,
                "price": price,
                "value": value,
                "pnl": value - cost,
            })
        arena_stake = int(player.arena["stake"]) if player.arena else 0
        peer_reserve = (
            int(player.peer_order["reserve"])
            if player.peer_order and player.peer_order["side"] == "buy" else 0
        )
        system_reserve = (
            int(player.system_order["reserve"])
            if player.system_order and player.system_order["side"] == "buy" else 0
        )
        return {
            "id": player.id,
            "name": player.name,
            "glyph": player.glyph,
            "color": player.color,
            "isHost": player.host,
            "isSimulated": False,
            "autopilot": player.autopilot,
            "style": player.style,
            "rank": rank,
            "ready": player.ready,
            "cash": int(player.cash),
            "reservedCash": int(player.reserved_cash),
            "frozen": {
                "arena": arena_stake,
                "peer": peer_reserve,
                "system": system_reserve,
                "total": int(player.reserved_cash),
            },
            "equity": equity,
            "returnPct": round((equity - START_BALANCE) / START_BALANCE * 100.0, 2),
            "holdingsValue": self._holdings_value(player),
            "holdings": holdings,
            "arena": dict(player.arena) if player.arena else None,
            "peerOrder": dict(player.peer_order) if player.peer_order else None,
            "systemOrder": dict(player.system_order) if player.system_order else None,
            "arenaNet": player.arena_net,
            "peerTrades": player.peer_trades,
            "systemTrades": player.system_trades,
            "realized": player.realized,
        }

    def view_for(self, player_id: str) -> dict[str, Any]:
        player = self._ensure_player(player_id)
        ordered = sorted(self.players.values(), key=lambda p: (-self._equity(p), p.seq))
        rank_map = {p.id: idx + 1 for idx, p in enumerate(ordered)}
        players_public = [self._public_player(p, rank_map[p.id]) for p in ordered]
        me = self._me_view(player, rank_map[player.id])

        featured = self.featured_ticker()
        stocks_view: dict[str, dict[str, Any]] = {}
        for defn in STOCK_DEFS:
            ticker = defn["ticker"]
            stock = self.stocks[ticker]
            stocks_view[ticker] = {
                "ticker": ticker,
                "name": stock["name"],
                "sector": stock["sector"],
                "glyph": stock["glyph"],
                "color": stock["color"],
                "desc": stock["desc"],
                "initialPrice": defn["initialPrice"],
                "price": int(stock["price"]),
                "openPrice": int(self.day_start_prices[ticker]),
                "fair": stock["fair"],
                "heat": stock["heat"],
                "newsImpact": stock["newsImpact"],
                "lastChangePct": stock["lastChangePct"],
                "history": list(stock["history"]),
                "todayNews": [item for item in self.news if item["ticker"] == ticker],
            }

        open_peer_orders = []
        for p in self.players.values():
            if p.peer_order:
                order = dict(p.peer_order)
                open_peer_orders.append({
                    "playerId": p.id,
                    "name": p.name,
                    "isSimulated": p.simulated,
                    "autopilot": p.autopilot,
                    "side": order["side"],
                    "ticker": order["ticker"],
                    "nameText": STOCK_BY_TICKER[order["ticker"]]["name"],
                    "qty": order["qty"],
                    "price": order["price"],
                    "seq": order["seq"],
                })

        up_pool = 0
        down_pool = 0
        count_up = 0
        count_down = 0
        for p in self.players.values():
            if p.arena:
                if p.arena["side"] == "up":
                    up_pool += int(p.arena["stake"])
                    count_up += 1
                else:
                    down_pool += int(p.arena["stake"])
                    count_down += 1

        index_value = self._index_value()
        stats = dict(self.module_stats)
        module_total = stats["arenaValue"] + stats["peerValue"] + stats["systemValue"]
        pvp_value = stats["arenaValue"] + stats["peerValue"]
        module_stats = {
            **stats,
            "totalValue": module_total,
            "pvpValue": pvp_value,
            "pvpShare": round(pvp_value / module_total, 4) if module_total else 0.0,
            "shares": {
                "arena": round(stats["arenaValue"] / module_total, 4) if module_total else 0.0,
                "peer": round(stats["peerValue"] / module_total, 4) if module_total else 0.0,
                "system": round(stats["systemValue"] / module_total, 4) if module_total else 0.0,
            },
        }
        return {
            "room": None,  # 由服务层填入房间号
            "day": self.day,
            "seed": self.seed,
            "maxPlayers": MAX_PLAYERS,
            "minPlayersAutoClose": MIN_PLAYERS_AUTO_CLOSE,
            "startingBalance": START_BALANCE,
            "featured": featured,
            "featuredName": STOCK_BY_TICKER[featured]["name"],
            "stockOrder": list(STOCK_ORDER),
            "stocks": stocks_view,
            "news": list(self.news),
            "index": {"value": index_value},
            "indexHistory": list(self.index_history),
            "players": players_public,
            "simulatedCount": sum(1 for p in self.players.values() if p.simulated),
            "humanCount": sum(1 for p in self.players.values() if not p.simulated),
            "autopilotCount": sum(1 for p in self.players.values() if not p.simulated and p.autopilot),
            "me": me,
            "openPeerOrders": open_peer_orders,
            "peerTrades": list(self.peer_trades),
            "lastReport": self.last_report,
            "arenaPool": {
                "ticker": featured,
                "up": up_pool,
                "down": down_pool,
                "total": up_pool + down_pool,
                "countUp": count_up,
                "countDown": count_down,
            },
            "rules": {
                "peerFeeRate": 0.0,
                "systemFeeRate": SYSTEM_FEE_RATE,
                "arenaMinStake": ARENA_MIN_STAKE,
                "arenaTarget": {"arena": 0.40, "peer": 0.30, "system": 0.30},
                "pvpTargetShare": 0.70,
                "orderMaxQty": ORDER_MAX_QTY,
                "priceMin": PRICE_MIN,
                "priceMax": PRICE_MAX,
                "dailyLimit": DAILY_LIMIT,
            },
            "moduleStats": module_stats,
            "serverTime": int(time.time()),
        }
