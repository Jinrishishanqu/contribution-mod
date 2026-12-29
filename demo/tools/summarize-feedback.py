#!/usr/bin/env python3
"""将本模组的本地反馈包合并为中文 Markdown。仅使用标准库，不解压、不联网。"""

import argparse
import json
import re
import struct
import sys
import time
import zipfile
import zlib
from collections import Counter, defaultdict
from datetime import datetime, timezone
from pathlib import Path

MIB = 1 << 20
MAX_BYTES, MAX_ROWS, MAX_LINE = 512 * MIB, 1_500_000, 16 * 1024
MAX_SECONDS, MAX_RUNS, MAX_PLAYERS = 60, 4096, 50000
SIDES = {"server": "服务端", "client": "客户端"}
SERVER_KINDS = {"join", "leave", "online_time", "account_created", "daily_checkin",
                "event_checkin", "activity_payout", "activity_score", "activity_support",
                "wallet", "task", "auction", "shop_purchase", "shop_reject", "stock_trade", "stock_reject", "stock_dividend",
                "ui_present", "company_hour", "company_dividend", "performance", "statistics_health",
                "project_lifecycle", "project_hour", "project_redemption", "raid_order", "raid_result", "raid_encounter"}
CLIENT_KINDS = {"client_ui_wait", "client_ui_visit", "client_ui_decode_error"}
GROUPS = dict(interaction="交互", bulk="批量", engineering="工程", exploration="探索")
INDUSTRIES = dict(construction_landscaping="土建园林", mining_metallurgy="采矿冶金",
                  energy_chemical="能源化工", processing_manufacturing="加工制造",
                  technology_magic="科技魔法", agriculture_forestry_livestock_fishery="农林牧渔",
                  military_food_medicine="军工食药", circulation_services="流通服务",
                  culture_education_livelihood="文教民生")
WALLET = dict(CHECK_IN="日常签到", EVENT_CHECK_IN="活动签到", DEVELOP="行为奖励", SHOP_BUY="商店",
              STOCK_BUY="股票买入", STOCK_SELL="股票卖出", STOCK="股票", REFUND="退还及领取",
              STOCK_DIVIDEND="股票分红", STOCK_REFUND="股票退还及领取",
              TASK_POST="任务托管", TASK_FEE="任务手续费", TASK_REWARD="任务奖励", TASK_REFUND="任务退款",
              AUCTION_BID="拍卖托管", AUCTION_REFUND="拍卖退款", LOTTERY_DRAW="商店抽奖",
              ADMIN="管理调整", SPEND="消费", BONUS="奖励", EXTERNAL="扩展", TAX="税费")
AUCTION_ACTIONS = dict(bid="出价", outbid="被超越", duplicate="未发放转退", claimed="领取退款", won="中标")
RAID_THEMES = dict(depot="分拣中心", frost="霜港冷库", forge="熔芯铸造厂", grove="雨冠遗庭",
                   dune="余晖王陵", reef="镜潮环宫", bloom="绯灯古镇", archive="星轨书库", other="其他场地")
RAID_GUIDES = dict(EXIT="最近出口", PATROL="外围巡检", POWER="接通一侧", CORE="停机取证", SURVEY="聚落寻珍", UNKNOWN="无引导记录")
RAID_ORDERS = dict(BUY="购买战备", SELL="单件回收", LIQUIDATE="批量回收", EXCHANGE="兑换到账")
RAID_RESULTS = {"EXTRACTED", "DEAD", "ABANDONED", "TIMEOUT", "INTERRUPTED"}
RAID_FIELD = ("parts", "parts_value", "resumes", "folds", "surveyed", "maneuvers", "counters")
RAID_TICKS = 30 * 60 * 20
# Only shipped encounter labels can reach reports. Keep this reader usable without a source checkout.
# The parity test compares these stable keys and names with RaidThreat.java.
RAID_ROSTER = {
    "depot": (
        {"foreman": "总控 · 监工", "gantry": "悬吊蟹 · 千钧", "dynamo": "磁轨 · 双极"},
        {"loader": "装卸班长", "sorter": "拨货螳", "scanbug": "校码蜂",
         "magpie": "衔钉鹊", "trolley": "退件斗车", "stamper": "连号压印机",
         "insulator": "瓷环蛛", "siren": "夜班警铃"}),
    "frost": (
        {"admiral": "霜港 · 末航船长", "iceclaw": "冰峡 · 对开钳", "aurora": "极光 · 风帆鳐"},
        {"harpoon": "冰舟猎手", "cub": "雪柜獭", "narrow": "海雾笛",
         "auk": "铁翼海雀", "icicle": "霜塔螺", "sealion": "浮标鼬",
         "sleigh": "破冰雪犁", "blizzard": "风雪眼"}),
    "forge": (
        {"smith": "炉主 · 赤砧", "crucible": "熔蜥 · 沸釉", "bellows": "风箱 · 铸肺"},
        {"caster": "铜甲铸工", "ladle": "走火铜勺", "chiseler": "裂锭甲虫",
         "flue": "烟囱鸮", "sparkbox": "电焊蝉", "coke": "煤壳蜗",
         "hammerhead": "铜轨锤鲨", "rivet": "铆弹螳"}),
    "grove": (
        {"warden": "林祖 · 百结", "pollen": "花粉 · 眠蛾", "snap": "藤口 · 覆杯"},
        {"herbalist": "棘叶祭司", "mantid": "翠枝螳", "apis": "琥珀蜂",
         "cap": "孢子伞", "thicket": "寄树蟹", "sylph": "轻风叶雀",
         "spider": "苔网蛛", "seedling": "森萤灯"}),
    "dune": (
        {"pharaoh": "日蚀 · 陵王", "stinger": "赤砂 · 七节尾", "solstice": "衔日 · 滚轮甲"},
        {"sandman": "逐日侍卫", "vulture": "碎陶秃鹫", "cobra": "陪陵沙蛇",
         "glass": "沙晶眼", "sundial": "晷针螳", "urns": "吞金罐",
         "quartz": "陵道角兽", "sarcophagus": "砂岩匣"}),
    "reef": (
        {"regent": "潮汐 · 螺后", "angler": "深渊 · 提饵鱼", "turtle": "珊瑚 · 负城龟"},
        {"cantor": "引潮歌者", "medusa": "潮晕水母", "prawn": "镜虾",
         "sheller": "砂冠螺", "piranha": "噬珠鱼", "kelp": "海带篮",
         "urchin": "涡刺海胆", "skate": "礁石小鳐"}),
    "bloom": (
        {"watchman": "末夜 · 灯判", "vixen": "纸火 · 三尾狐", "taiko": "花鼓 · 雷蛙"},
        {"courier": "提灯行者", "paperkite": "绢尾纸鸢", "masker": "笑面狮",
         "charm": "风铃猫", "wax": "烛芯貉", "dancer": "绯袖蝶",
         "firework": "窜天筒", "gong": "古镇铜锣"}),
    "archive": (
        {"archivist": "万卷 · 司辰", "palimpsest": "残卷 · 墨螅", "astrolabe": "天枢 · 刻度鲸"},
        {"scribe": "巡星录事", "compassbug": "子午天牛", "globe": "倒悬仪",
         "owl": "卷宗鸮", "bookworm": "蚀页蠹", "spindle": "纺星蛛",
         "libra": "夜读灯", "echobox": "封缄书匣"}),
}
TASK_ACTIONS = dict(posted="发布", accepted="接取", abandoned="放弃", cancelled="撤回",
                    paid="奖励到账", refunded="退款到账")
TASK_GOALS = dict(carrots="收割成熟胡萝卜", end_stone="挖掘末地石", wheat="收割成熟小麦",
                  obsidian="挖掘黑曜石", oak_log="砍伐橡木原木", potatoes="收割成熟马铃薯",
                  deepslate="挖掘深板岩", nether_wart="收割成熟下界疣", stone="挖掘石头",
                  debris="开采远古残骸", sand="挖掘沙子", wiring="铺设红石线",
                  sticky_piston="放置黏性活塞", rails="铺设普通铁轨", crafter="制作合成器",
                  bricks="放置石砖", comparator="放置红石比较器", hopper="放置漏斗",
                  sea_lantern="放置海晶灯", observer="合成侦测器", powered_rail="铺设动力铁轨",
                  glass="放置透明玻璃", dropper="合成投掷器", repeater="放置红石中继器",
                  breeding="繁殖动物", archaeology="刷出考古物品", fishing="钓获物品",
                  till="锄出耕地", trade="与村民交易", honey="采收蜂蜜或蜜脾",
                  hostile="击杀敌对生物", vault="开启试炼宝库", shear="剪取生物产物")
SURFACES = dict(contribution="贡献值", stock="股票", shop="商店", skin="皮肤")
PAGES = dict(home="首页", profile="个人", activity="个人贡献回执", industries="行业", checkin="签到", history="流水",
             ranking="排行", ranking_menu="排行菜单", accounts="账户", message="提示", market="行情",
             portfolio="持仓", detail="详情", sort="排序", chart="图表", metrics="指标", review="核对",
             receipt="回执", sectors="行业概况", rules="规则", catalog="目录", admin="管理",
             editor="编辑", preview="预览", notice="提示", showcase="陈列")
PRODUCTS = dict(skin="武器皮肤", vanity="展示小物", physical="实物")
PROJECT_PHASES = dict(PREVIEW="预告", ACTIVE="上市", RETIRING="转为只卖", CLOSED="已清算")
MAX_HOUR = 253402300799 // 3600
REASONS = dict(balance="余额不足", owned="已解锁", revision="商品已改动", quote_changed="报价改变",
               rolling_limit="滚动买入上限", portfolio_limit="总持仓上限", industry_limit="行业上限",
               frequency="次数限制", locked="新买股份锁定", shares="股数不足", share_limit="股数上限",
               sell_only="仅可卖出", retiring_closed="退市卖出时段已过", not_open="尚未开市",
               day_pending="待日结", hour_pending="待小时结算", clock_stale="时钟过期",
               clock_ahead="时钟超前", amount_limit="金额超限", balance_limit="余额上限",
               unlisted="已下架", listing="股票不可用", account="账户异常", invalid="参数无效",
               cosmetic_quantity="外观份数", size_limit="数量限制", payment="支付失败",
               item="物品不可用", unsupported="不支持", conflict="请求冲突")
ACTIONS = dict(mine="挖掘", place="放置", use="使用", premium="矿物", craft="合成", recipe="配方")
ITEMS = dict(stone="石头", netherrack="下界岩", deepslate="深板岩", tuff="凝灰岩", dirt="泥土",
             cobblestone="圆石", granite="花岗岩", diorite="闪长岩", andesite="安山岩", sand="沙子",
             gravel="沙砾", ancient_debris="远古残骸", diamond_ore="钻石矿石", end_stone="末地石",
             glass="玻璃", obsidian="黑曜石", redstone_wire="红石线", hopper="漏斗", piston="活塞")
EVENTS = {"culture/bell": "敲钟", "entity/kill_hostile": "击杀敌对生物", "entity/kill": "击杀生物",
          "service/villager_trade": "村民交易", "travel/land": "陆地行进", "travel/swim": "游泳",
          "logistics/distance/elytra": "鞘翅飞行", "collect/fishing": "钓鱼", "tech/wire": "调整红石线",
          "explore/biome": "探索群系", "explore/structure": "探索结构", "entity/breed": "繁殖动物",
          "modify/bone_meal": "使用骨粉", "tech/repeater": "调整中继器", "tech/controls": "操作开关"}
NO_DATA = "无样本"


def names():
    # 只展示脚本内置或本地项目目录提供的名称。压缩包中的任意字符串均不回显。
    root = Path(__file__).resolve().parent.parent.parent
    cosmetics = {}
    projects = {}
    rules = {"contribution:" + k: v for k, v in EVENTS.items()}
    rules["other"] = "批次内合并的其余规则"
    items = {"minecraft:" + k: v for k, v in ITEMS.items()}
    try:
        for row in json.loads((root / "code/src/main/resources/contribution/cosmetics.json").read_text("utf-8")):
            cosmetics[row["key"]] = row["name"]
    except (OSError, ValueError, KeyError, TypeError):
        pass
    try:
        for row in json.loads((root / "code/src/main/resources/contribution/project-companies.json").read_text("utf-8")):
            projects[row["key"]] = row["name"]
    except (OSError, ValueError, KeyError, TypeError):
        pass
    try:
        items.update(json.loads((root / "documentation/source/site/names.json").read_text("utf-8")))
    except (OSError, ValueError, TypeError):
        pass
    for action, verb in ACTIONS.items():
        for item, label in items.items():
            rules[action + "/" + item] = verb + " · " + label
    return cosmetics, rules, projects


class Limit(Exception):
    """停止分析而非默默截断。"""


def require(condition):
    if not condition:
        raise ValueError()


def number(row, key, lower=0, upper=2**63 - 1):
    value = row[key]
    require(type(value) is int and lower <= value <= upper)
    return value


def flag(row, key):
    require(type(row[key]) is bool)
    return row[key]


def token(row, key):
    value = row[key]
    require(isinstance(value, str) and 0 < len(value) <= 128)
    return value


def identity(row):
    side, run = token(row, "side"), token(row, "run")
    require(side in SIDES and re.fullmatch("[0-9a-f]{16}", run))
    return side, run


def table(out, header, rows):
    if not rows:
        return
    out.extend(["", "| " + " | ".join(header.split()) + " |", "|" + " --- |" * len(header.split())])
    for row in rows:
        out.append("| " + " | ".join(map(str, row)) + " |")
    out.append("")


def rate(n, d):
    return f"{n / d:.1%}" if d else NO_DATA


def points(units):
    return f"{units // 20}.{units % 20 * 5:02d}".rstrip("0").rstrip(".")


def ranked(groups, key="n"):
    return sorted(groups.items(), key=lambda kv: (-kv[1][key], kv[0]))


def add(counter, **values):
    counter["n"] += 1
    counter.update(values)


def metrics(row, counter, totals, peaks):
    values = {k: number(row, k) for k in totals.split()}
    values.update({k: max(counter[k], number(row, k)) for k in peaks.split()})
    for k in totals.split():
        values[k] += counter[k]
    counter["n"] += 1
    for k, value in values.items():
        counter[k] = value


def p95(counts):
    remaining = (sum(counts.values()) * 95 + 99) // 100
    for ms, count in sorted(counts.items()):
        remaining -= count
        if remaining <= 0:
            return ms
    return NO_DATA


class Report:
    def __init__(self):
        self.start = time.monotonic()
        self.rows = self.total_bytes = self.files = 0
        self.stats, self.kinds = Counter(), Counter()
        self.seen, self.dropped, self.loss = defaultdict(dict), Counter(), Counter()
        self.first, self.last, self.people = {}, {}, {}
        self.players = defaultdict(set)
        self.awards = Counter()
        self.buyers, self.participants = defaultdict(set), defaultdict(set)
        self.cosmetics, self.rules, self.project_names = names()
        self.wallet, self.shop, self.popular = (defaultdict(Counter) for _ in range(3))
        self.tasks, self.activity_pages = defaultdict(Counter), Counter()
        self.task_money, self.auctions = Counter(), Counter()
        self.enemies = defaultdict(Counter)
        self.raid_orders, self.raid_groups = defaultdict(Counter), defaultdict(Counter)
        self.scores, self.sectors, self.by_rule = (defaultdict(Counter) for _ in range(3))
        self.trades, self.rejects = defaultdict(Counter), defaultdict(Counter)
        self.phases, self.redemptions = Counter(), Counter()
        self.lifecycle, self.project_quotes = {}, {}
        self.preview = None
        self.perf, self.queue, self.dividend = Counter(), Counter(), Counter()
        self.pages, self.visits, self.waits = (defaultdict(Counter) for _ in range(3))
        self.destinations = defaultdict(Counter)
        self.amounts = Counter()

    def check(self):
        if (self.rows > MAX_ROWS or self.files > 4096 or self.total_bytes > MAX_BYTES
                or len(self.seen) > MAX_RUNS or len(self.people) > MAX_PLAYERS
                or len(self.lifecycle) + len(self.project_quotes) > 8192
                or time.monotonic() - self.start > MAX_SECONDS):
            raise Limit()

    def line(self, line, expected):
        row = json.loads(line.decode("utf-8"))
        require(isinstance(row, dict) and number(row, "v") == 1)
        key = identity(row)
        side = key[0]
        require(expected is None or expected == side)
        seq, at = number(row, "seq", 1), number(row, "at", 0, 253402300799)
        kind = token(row, "kind")
        require(re.fullmatch("[a-z][a-z0-9_]{0,63}", kind))
        # 每 256 条相邻序号共用一个位图，旧片段与后来的整包可以任意顺序输入。
        page, offset = divmod(seq, 256)
        bits = self.seen[key].get(page, 0)
        if bits & (1 << offset):
            self.stats["duplicates"] += 1
            return
        if kind == "loss":
            self.loss[key] += number(row, "count")
        elif kind == "stop":
            self.dropped[key] = max(self.dropped[key], number(row, "dropped"))
        elif kind in CLIENT_KINDS:
            require(side == "client")
            self.client(kind, row)
        elif kind in SERVER_KINDS:
            require(side == "server")
            self.server(kind, row)
        elif kind not in {"start", "server_role", "economy_rules", "score_rules"}:
            self.stats["unknown"] += 1
            kind = "unknown"
        self.seen[key][page] = bits | (1 << offset)
        self.first[side] = min(at, self.first.get(side, at))
        self.last[side] = max(at, self.last.get(side, at))
        self.stats[side] += 1
        self.kinds[kind] += 1

    def server(self, kind, row):
        if kind == "performance":
            metrics(row, self.perf, "elapsed_ms ticks tick_us over_50_ms over_100_ms over_250_ms "
                    "callback_us jobs failures rejected wait_us db_us",
                    "max_tick_us max_callback_us max_online max_wait_us max_db_us")
            return
        if kind == "statistics_health":
            metrics(row, self.queue, "", "pending_batches pending_keys buffered_keys")
            self.queue["full"] += row.get("buffer_full") is True
            self.queue["journal"] += row.get("journal_full") is True
            return
        if kind == "company_dividend":
            require(number(row, "distributed") == number(row, "paid") + number(row, "pending"))
            metrics(row, self.dividend, "budget distributed paid pending recipients", "")
            return
        if kind == "company_hour":
            self.amounts[kind] += number(row, "work_units")
            return
        if kind in {"project_lifecycle", "project_hour"}:
            # 补算和跨包合并可能乱序，按业务小时选最后一条，不相加滚动窗口。
            stock = number(row, "stock_id")
            hour = number(row, "epoch_hour", 0, MAX_HOUR)
            name = self.project_names.get(token(row, "project"), "未收录项目")
            if kind == "project_lifecycle":
                phase = token(row, "phase")
                require(phase in PROJECT_PHASES and (stock == 0) == (phase == "PREVIEW"))
                end = number(row, "end_hour", hour, MAX_HOUR)
                self.phases[phase] += 1
                if stock == 0:
                    self.preview = max(self.preview or (), (hour, end, name))
                else:
                    record = (hour, list(PROJECT_PHASES).index(phase), end, name, phase)
                    self.lifecycle[stock] = max(self.lifecycle.get(stock, ()), record)
            else:
                day, week = number(row, "points_24h"), number(row, "points_168h")
                fair, price = number(row, "fair", 1), number(row, "price", 1)
                require(stock > 0 and day <= week and price >= fair)
                quote = (hour, day, week, fair, price, number(row, "supply"), name)
                self.project_quotes[stock] = max(self.project_quotes.get(stock, ()), quote)
            return
        player = token(row, "player")
        require(re.fullmatch("p_[0-9a-f]{24}", player))
        pid = self.people.setdefault(player, len(self.people))
        if kind == "online_time":
            self.amounts[kind] += number(row, "seconds")
        elif kind in {"daily_checkin", "event_checkin", "activity_payout"}:
            self.amounts[kind] += number(row, "amount")
        elif kind == "wallet":
            value = number(row, "delta", -(2**63))
            flow = token(row, "type")
            if "flow" in row and token(row, "flow") in WALLET:
                flow = row["flow"]
            label = WALLET.get(flow, "其他")
            for name in (label, "合计"):
                add(self.wallet[name], income=max(0, value), spent=max(0, -value), net=value)
            if flow in ("TASK_REWARD", "TASK_POST", "TASK_REFUND", "TASK_FEE"):
                bucket = flow
                if flow == "TASK_REWARD":
                    change = row.get("income_delta")
                    if type(change) is not int or change not in (0, value) or value <= 0:
                        bucket = "unknown"
                    else:
                        bucket = "system" if change else "transfer"
                elif (value >= 0 if flow in ("TASK_POST", "TASK_FEE") else value <= 0):
                    bucket = "unknown"
                self.task_money[bucket] += value
        elif kind == "raid_order":
            action = token(row, "action")
            delta = number(row, "delta", -(2**31), 2**31 - 1)
            number(row, "credits", 0, 2**31 - 1)
            require(action in RAID_ORDERS and delta != 0 and (action == "BUY") == (delta < 0))
            add(self.raid_orders[action], delta=delta)
        elif kind == "raid_result":
            self.raid_result(row)
        elif kind == "raid_encounter":
            self.raid_encounter(row)
        elif kind == "auction":
            action = token(row, "action")
            require(action in AUCTION_ACTIONS)
            amount = number(row, "amount", 1, 2**31 - 1)
            self.auctions[action] += 1
            if action == "won":
                self.auctions["settled"] += amount
            if action in ("bid", "claimed"):
                self.players["auction_active"].add(pid)
        elif kind == "task":
            action = token(row, "action")
            require(action in TASK_ACTIONS)
            goal = TASK_GOALS.get(token(row, "goal"), "未收录任务")
            number(row, "reward", 5, 200)
            self.tasks[goal][action] += 1
            if action not in {"paid", "refunded"}:
                self.players["task_active"].add(pid)
        elif kind == "activity_score":
            raw, disc = number(row, "raw_points") * 20, number(row, "discounted_units")
            paid, hour, day = (number(row, k) for k in ("paid_units", "hour_lost_units", "day_lost_units"))
            require(raw >= disc == paid + hour + day)
            group = GROUPS.get(token(row, "group"), "其他")
            industry = INDUSTRIES.get(token(row, "industry").partition(":")[2], "其他")
            rule = token(row, "rule")
            label = self.rules.get(rule, ACTIONS.get(rule.partition("/")[0], "事件") + " · 未细分")
            for summary in (self.scores["合计"], self.scores[group], self.sectors[industry], self.by_rule[label]):
                add(summary, raw=raw, decay=raw-disc, paid=paid, hour=hour, day=day)
            self.participants[group, "all"].add(pid)
            if hour:
                self.participants[group, "hour"].add(pid)
            if day:
                self.participants[group, "day"].add(pid)
            if row.get("late") is True:
                self.amounts["late"] += paid
            if row.get("prospect") is True:
                self.amounts["prospect"] += paid
            if paid:
                self.players["earned"].add(pid)
        elif kind == "activity_support":
            self.amounts[kind] += number(row, "bonus_units")
        elif kind == "shop_purchase":
            product = PRODUCTS.get(token(row, "product"), "其他")
            quantity, paid = number(row, "quantity", 1), number(row, "paid")
            if product in ("武器皮肤", "展示小物"):
                name = self.cosmetics.get(token(row, "cosmetic"), product + " · 未细分")
                add(self.popular[name], quantity=quantity, paid=paid)
                self.buyers["cosmetic"].add(pid)
                self.buyers[name].add(pid)
            add(self.shop[product], quantity=quantity, paid=paid)
            self.buyers[product].add(pid)
        elif kind == "stock_dividend":
            award = number(row, "award")
            require(award == number(row, "paid") + number(row, "pending"))
            require(award <= number(row, "eligible_shares", 1))
            # 零分配仍代表有资格。个人明细只用于去重人数和集中度。
            self.awards[pid] += award
        elif kind == "project_redemption":
            number(row, "stock_id", 1)
            number(row, "epoch_hour", 0, MAX_HOUR)
            number(row, "fair", 1)
            number(row, "balance", 0, 2**31 - 1)
            shares = number(row, "quantity", 1, number(row, "supply", 1))
            gross, fee = number(row, "gross", 1), number(row, "fee")
            paid, pending = number(row, "paid"), number(row, "pending")
            require(gross - fee == paid + pending)
            add(self.redemptions, shares=shares, gross=gross, fee=fee, paid=paid, pending=pending)
        elif kind == "stock_trade":
            direction = "买入" if flag(row, "buy") else "卖出"
            quantity, gross, fee = number(row, "quantity", 1), number(row, "gross"), number(row, "fee")
            add(self.trades[direction], quantity=quantity, gross=gross, fee=fee)
        elif kind in {"stock_reject", "shop_reject"}:
            target = "商店" if kind == "shop_reject" else ("买入" if flag(row, "buy") else "卖出")
            code = token(row, "code")
            reason = "结果待确认" if code == "unavailable" else REASONS.get(code, "其他")
            self.rejects[target][reason] += 1
        elif kind == "ui_present":
            surface = SURFACES.get(token(row, "surface"), "其他")
            mode = token(row, "mode")
            require(mode in ("vanilla", "client"))
            self.pages[surface][mode] += 1
            if row["surface"] == "contribution" and row.get("page") == "activity":
                self.activity_pages[mode] += 1
        self.players[kind].add(pid)

    def raid_encounter(self, row):
        theme = token(row, "theme")
        outcome = token(row, "outcome")
        require(theme in RAID_ROSTER and outcome in RAID_RESULTS and outcome != "INTERRUPTED")
        party, contested = number(row, "party", 1, 6), flag(row, "contested")
        require(party > 1 or not contested)
        bosses, elites = RAID_ROSTER[theme]
        require(token(row, "west") != token(row, "east"))
        # Validate the entire event before counting even the first slot.
        checked = []
        for slot, pool in (("boss", bosses), ("west", elites), ("east", elites)):
            key = token(row, slot)
            require(key in pool)
            near, down = flag(row, slot + "_near"), flag(row, slot + "_down")
            targets, exposed, counters = (number(row, slot + "_" + k, 0, RAID_TICKS)
                                          for k in ("targets", "exposed", "counters"))
            checked.append((key, near, down, targets, exposed, counters))
        for key, near, down, targets, exposed, counters in checked:
            add(self.enemies[key], near=int(near), targets=targets, exposed=exposed,
                counters=counters, down=int(down), wins=int(near and outcome == "EXTRACTED"))

    def raid_result(self, row):
        theme, guide, outcome = (token(row, k) for k in ("theme", "guide", "outcome"))
        require(theme in RAID_THEMES and guide in RAID_GUIDES and outcome in RAID_RESULTS)
        party, contested = number(row, "party", 1, 6), flag(row, "contested")
        require(party > 1 or not contested)
        mode = "争夺" if contested else "合作" if party > 1 else "单人"
        earned, bonus = number(row, "earned"), number(row, "first_bonus")
        kit, loss = number(row, "kit_value"), number(row, "lost_value")
        cargo, value = number(row, "carried", 0, 14), number(row, "cargo_value")
        ticks, kills = number(row, "ticks", 0, RAID_TICKS), number(row, "kills")
        stations, core = number(row, "stations", 0, 2), flag(row, "core")
        equipped = flag(row, "equipped")
        number(row, "credits", 0, 2**31 - 1)
        won, interrupted = outcome == "EXTRACTED", outcome == "INTERRUPTED"
        require(bonus <= earned and (won or not earned) and loss <= kit)
        require(not interrupted or loss == 0)
        require(won or interrupted or loss == kit)
        require(not equipped or kit > 0)
        observed = guide != "UNKNOWN"
        # Older receipts carry no field counts. Do not report them as players who chose zero.
        extra = None
        if all(k in row for k in RAID_FIELD):
            extra = {k: number(row, k, 0, 2**31 - 1) for k in RAID_FIELD}
            require((extra["parts"] == 0) == (extra["parts_value"] == 0))
            require(extra["surveyed"] <= 12)
        # Only aggregate validated fixed labels. Do not use notes, player IDs or raw field values.
        for key in ["全部", mode, RAID_THEMES[theme], RAID_GUIDES[guide]]:
            group = self.raid_groups[key]
            group[outcome] += 1
            if interrupted:
                continue
            add(group, earned=earned, bonus=bonus, kit=kit, loss=loss, equipped=int(equipped),
                recovered=value if won else 0, brought=cargo if won else 0)
            if observed:
                group.update(observed=1, ticks=ticks, kills=kills, stations=stations, cores=int(core),
                             lost_cargo=value if not won else 0)
                if extra is not None:
                    group.update(extra)
                    group.update(sample=1, worked=int(extra["parts"] > 0),
                                 active_gear=int(extra["maneuvers"] > 0),
                                 countered=int(extra["counters"] > 0))

    def client(self, kind, row):
        name = SURFACES.get(token(row, "surface"), "其他")
        if kind == "client_ui_wait":
            ms = number(row, "wait_ms", 0, 30000)
            target = row.get("to_page")
            if isinstance(target, str) and target in PAGES:
                add(self.destinations[name + " · " + PAGES[target]], wait=ms, slow=int(ms >= 500))
            self.waits[name][ms] += 1
        elif kind == "client_ui_visit":
            metrics(row, self.visits[name], "duration_ms frames gaps_100ms slow_extracts requests responses",
                    "longest_gap_ms max_extract_ms")

    def archive(self, path):
        # 原版导出用普通 ZIP。先限制中央目录，避免解析大量伪造目录条目。
        with path.open("rb") as source:
            size = source.seek(0, 2)
            if size > MAX_BYTES:
                raise Limit()
            source.seek(max(0, size - 65557))
            tail = source.read()
            offset = tail.rfind(b"PK\x05\x06")
            require(offset >= 0 and offset + 22 <= len(tail))
            entries, directory = struct.unpack_from("<HI", tail, offset + 10)
            if entries > 4096 or directory > MIB:
                raise Limit()
            with zipfile.ZipFile(source) as archive:
                self.files += len(archive.filelist)
                self.total_bytes += sum(i.file_size for i in archive.filelist)
                self.check()
                side = None
                try:
                    manifest = archive.getinfo("manifest.json")
                    require(manifest.file_size <= 65536)
                    data = json.loads(archive.read(manifest))
                    require(isinstance(data, dict) and number(data, "schema") == 1)
                    key = identity(data)
                    self.dropped[key] = max(self.dropped[key], number(data, "dropped_this_run"))
                    side = key[0]
                except (ValueError, KeyError, TypeError, RecursionError, zipfile.BadZipFile, zlib.error):
                    self.stats["manifest"] += 1
                parts = [i for i in archive.filelist if re.fullmatch(r"events/[^/\\]+\.jsonl", i.filename)]
                require(parts)
                for info in parts:
                    if info.file_size > 8 * MIB:
                        raise Limit()
                    self.check()
                    with archive.open(info) as stream:
                        while True:
                            line = stream.readline(MAX_LINE + 1)
                            if not line:
                                break
                            self.rows += 1
                            if self.rows % 512 == 0:
                                self.check()
                            if len(line) > MAX_LINE:
                                self.stats["bad"] += 1
                                while line and not line.endswith(b"\n"):
                                    line = stream.readline(MAX_LINE + 1)
                                continue
                            try:
                                self.line(line, side)
                            except (ValueError, KeyError, TypeError, RecursionError):
                                self.stats["bad"] += 1
                self.stats["zip"] += 1

    def render(self):
        s, k, a = self.stats, self.kinds, self.amounts
        losses = sum(max(self.dropped[r], self.loss[r]) for r in set(self.dropped) | set(self.loss))
        out = ["# 贡献值模组反馈摘要", "",
               f"已读 {s['zip']} 包，异常包 {s['broken']}，清单异常 {s['manifest']}。"
               f"去重后 {s['server'] + s['client']} 条，跳过重复 {s['duplicates']} 条，格式错误 {s['bad']} 条，"
               f"未识别事件 {s['unknown']} 条。", "",
               f"日志报告丢弃至少 {losses} 条。按端与运行批次分别取丢弃增量之和与累计计数的较大值。"
               "过期清理、关闭记录及未导出的时段也会留下缺口。异常包可能只读到部分记录。"]
        def stamp(t):
            return datetime.fromtimestamp(t, timezone.utc).strftime("%Y-%m-%d %H:%M:%S")
        table(out, "来源 首条记录（UTC） 末条记录（UTC） 去重条数",
              [(label, stamp(self.first[side]), stamp(self.last[side]), s[side])
               for side, label in SIDES.items() if s[side]])
        out.extend(["", "## 活跃与签到", "", "人数按服务端假名去重。跨服或重置密钥后可能重复计人。"
                    "在线含挂机，只累加新增秒数。计分人数只含实际增加行为进度的玩家。"])
        active = set().union(*(self.players[t] for t in ("join", "online_time", "earned", "daily_checkin",
                             "event_checkin", "shop_purchase", "stock_trade", "ui_present", "task_active",
                             "auction_active", "raid_order", "raid_result")))
        if active:
            out.append(f"\n观察到 {len(active)} 名活跃玩家，按进服、在线、有效计分、签到、主动操作任务或拍卖、搜打撤结算或战备交易、成交或收到界面中的任一项计入。")
        if k["online_time"]:
            out.append(f"\n累计在线 {a['online_time'] / 3600:.2f} 人时（{a['online_time']} 秒）。")
        labels = {"join": "进入服务器", "online_time": "在线记录", "earned": "有效行为计分",
                  "daily_checkin": "日常签到", "event_checkin": "活动签到", "activity_payout": "行为奖励发放"}
        table(out, "行为 人数 次数或记录数 发放贡献值",
              [(v, len(self.players[t]), k[t] if t != "earned" else "—",
                a[t] if t in {"daily_checkin", "event_checkin", "activity_payout"} else "—")
               for t, v in labels.items() if k[t] or (t == "earned" and k["activity_score"])])
        if not any(k[t] for t in labels) and not k["activity_score"]:
            out.append("\n" + NO_DATA)
        out.extend(["", "## 钱包收支", "", "仅加总钱包余额变化。签到、订单、股票、分红等业务明细均不重复计入。"])
        if self.wallet:
            table(out, "类型 笔数 流入 支出 净变化",
                  [(n, c["n"], c["income"], c["spent"], c["net"]) for n, c in ranked(self.wallet)])
        else:
            out.append("\n" + NO_DATA)
        if self.task_money:
            m = self.task_money
            out.extend(["", "### 任务资金拆分", "",
                        f"系统增发 {m['system']} 点，玩家委托转入 {m['transfer']} 点，手续费 {-m['TASK_FEE']} 点。"
                        "上述金额已计入钱包。"])
            if "unknown" in m:
                out.append(f"来源或方向未确认的流水净额 {m['unknown']} 点。缺少可靠的累计收入变化，暂不推算托管增量。")
            else:
                delta = -m["TASK_POST"] - m["TASK_REFUND"] - m["transfer"]
                out.append(f"按本批流水推算，委托本金托管净增 {delta} 点（含待领）。"
                           "仅在全服同窗、无漏记时成立。负数可来自以前的委托。")
        self.raid_report(out)
        self.enemy_report(out)
        if self.auctions or "拍卖托管" in self.wallet or "拍卖退款" in self.wallet:
            out.extend(["", "### 拍卖", ""])
            if self.auctions:
                table(out, " ".join(AUCTION_ACTIONS.values()),
                      [tuple(self.auctions[k] for k in AUCTION_ACTIONS)])
                out.append(f"观察到中标金额 {self.auctions['settled']} 点。中标仅结转已有托管，不重复扣款。")
            out.append("拍卖托管与退款的差额还会受跨期出价和待退金额影响。出价次数含本人补价，不能当作成交次数。")
        if self.tasks:
            out.extend(["", "## 任务与委托", "",
                        "按模板统计已提交的操作次数。系统任务无需玩家发布，接取后可放弃再领。"
                        "到账可能跨期或发生在离线时，不能据此推算完成率。金额只计入钱包收支。"])
            table(out, "任务模板 " + " ".join(TASK_ACTIONS.values()),
                  [(name, *(counts[action] for action in TASK_ACTIONS))
                   for name, counts in sorted(self.tasks.items())])
        out.extend(["", "## 活跃分与上限损失", ""])
        if self.scores:
            out.append("下表均为活跃分。原始分先折减，再依次扣除小时和日上限损失。"
                       "每 1,000 实得分积累 1 点贡献值进度，实际发放另见上表。")
            for label, groups in (("计分组", self.scores), ("行业", self.sectors), ("规则（前十）", self.by_rule)):
                table(out, label + " 原始 折减损失 小时损失 日损失 实得",
                      [(n, *(points(c[f]) for f in ("raw", "decay", "hour", "day", "paid")))
                       for n, c in ranked(groups, "paid")[:10]])
            affected = []
            for group, _ in ranked(self.scores, "paid"):
                if group == "合计":
                    continue
                people = self.participants[group, "all"]
                hour, day = self.participants[group, "hour"], self.participants[group, "day"]
                lost = len(hour | day)
                affected.append((group, len(people), len(hour), len(day), lost, rate(lost, len(people))))
            table(out, "计分组 有行为人数 小时上限损失人数 日上限损失人数 任一上限损失人数 受影响比例", affected)
            out.append("有行为人数含计分后实得为零的玩家。仅统计触顶后实际损失分数的人，同组内同时受两种上限影响只计一人。\n")
            out.append(f"实得中勘探附加 {points(a['prospect'])} 分，迟到记录 {points(a['late'])} 分。"
                       "批次仅保留部分具名规则，其余合并。具名规则的总分是下界，未匹配本地名称的规则按动作归类。")
        else:
            out.append(NO_DATA)
        if k["activity_support"]:
            out.append(f"\n另有行业扶持 {points(a['activity_support'])} 分。")
        out.extend(["", "## 商店与外观", ""])
        if not self.shop:
            out.append("成交" + NO_DATA)
        else:
            spent = sum(c["paid"] for c in self.shop.values())
            cosmetic = sum(c["paid"] for c in self.popular.values())
            share = f"占商店总消费 {rate(cosmetic, spent)}" if spent else "商店无实付金额，无法计算占比"
            out.append(f"商店买家 {len(self.players['shop_purchase'])} 人，订单实付 {spent} 点。"
                       f"外观买家 {len(self.buyers['cosmetic'])} 人，外观实付 {cosmetic} 点，{share}。"
                       "买家按人去重，跨品类人数不能直接相加。")
        for label, groups in (("品类", self.shop), ("外观销量前十", self.popular)):
            table(out, label + " 订单数 份数 实付贡献值 买家人数",
                  [(n, c["n"], c["quantity"], c["paid"], len(self.buyers[n]))
                   for n, c in ranked(groups, "quantity")[:10]])
        out.extend(["", "## 股票与分红", ""])
        if not self.trades:
            out.append("成交" + NO_DATA)
        table(out, "方向 成交笔数 股数 成交毛额 手续费",
              [(n, c["n"], c["quantity"], c["gross"], c["fee"]) for n, c in ranked(self.trades)])
        if k["company_hour"]:
            out.append(f"公司结算期间新增业绩 {points(a['company_hour'])} 分。")
        d = self.dividend
        if d:
            out.append(f"\n有预算的公司周结算共 {d['n']} 次，预算 {d['budget']}，已分配 {d['distributed']}，"
                       f"当场到账 {d['paid']}，结算时暂存 {d['pending']}，获分红 {d['recipients']} 人次。")
        else:
            out.append("\n公司分红结算" + NO_DATA)
        if self.awards:
            distributed = sum(self.awards.values())
            recipients = sum(value > 0 for value in self.awards.values())
            if distributed:
                share = rate(max(self.awards.values()), distributed)
                concentration = f"分得最多的一人占全部明细分配额的比例为 {share}。"
            else:
                concentration = "无分配金额，无法计算个人占比。"
            out.append(f"\n股东明细中有资格 {len(self.awards)} 人，实际分得 {recipients} 人。"
                       f"{concentration}"
                       "按观察期内各公司各周累计分配额计算，含暂存款。旧包缺少的股东明细不参与计算。")
        else:
            out.append("\n股东分配明细" + NO_DATA)
        self.project_report(out, stamp)
        out.extend(["", "## 下单反馈", "", "拒绝率按拒绝笔数除以成交与拒绝笔数之和。结果待确认的请求单列，未计入分母。"])
        orders = []
        for name in ("商店", "买入", "卖出"):
            done = k["shop_purchase"] if name == "商店" else self.trades.get(name, Counter())["n"]
            reasons = self.rejects[name].copy()
            pending = reasons.pop("结果待确认", 0)
            rejected = sum(reasons.values())
            if done + pending + rejected:
                top = "、".join(f"{label} {count}" for label, count in reasons.most_common(5))
                orders.append((name, done, rejected, rate(rejected, rejected + done), pending, top or "—"))
        table(out, "渠道 成交 拒绝 拒绝率 待确认 主要拒绝原因与笔数", orders)
        if not orders:
            out.append("\n" + NO_DATA)
        self.performance(out)
        self.interfaces(out)
        return "\n".join(out).rstrip() + "\n"

    def raid_report(self, out):
        if not self.raid_orders and not self.raid_groups:
            return
        out.extend(["", "## 搜打撤与战备点", "",
                    "按个人结算统计，同一场多人分别计数。中断退装单列，撤离率分母不含中断。"
                    "各行分别按模式、场地和出发时选择的引导切分，勿跨行加总。引导不代表实际路线。"])
        total = self.raid_groups.get("全部", Counter())
        rows, field, choices = [], [], []
        for label in ["全部", "单人", "合作", "争夺", *RAID_THEMES.values(), *RAID_GUIDES.values()]:
            group = self.raid_groups.get(label)
            if not group:
                continue
            n, wins = group["n"], group["EXTRACTED"]
            rows.append((label, n, wins, group["DEAD"], group["ABANDONED"], group["TIMEOUT"],
                         group["INTERRUPTED"], rate(wins, n), rate(group["equipped"], n)))
            seen = group["observed"]
            if seen:
                field.append((label, seen, f"{group['ticks'] / seen / 20:.1f}", group["kills"],
                              group["stations"], group["cores"], group["lost_cargo"]))
            sample = group["sample"]
            if sample:
                choices.append((label, sample, rate(group["worked"], sample), group["parts"],
                                group["parts_value"], group["resumes"], group["folds"], group["surveyed"],
                                rate(group["active_gear"], sample), group["maneuvers"],
                                rate(group["countered"], sample), group["counters"]))
        table(out, "分组 出击 撤离 阵亡 放弃或掉线 超时 中断 撤离率 带武器或防具率", rows)
        table(out, "分组 有现场数据 人均游戏秒 击倒 接电 停机 遗失物资估值", field)
        if choices:
            out.append("以下只含有完整现场计数的非中断人次。比例为至少发生一次的人次占比，"
                       "不代表遇敌后的成功率。改装估值按已耗零件的回收价合计，不计入现金流。")
            table(out, "分组 样本人次 改装占比 耗件 改装估值 续读秒 折页 寻珍 主动装备占比 动作数 反制占比 反制数", choices)
        if rows:
            out.append(f"共带回 {total['brought']} 件，按回收报价估值 {total['recovered']}，"
                       f"带入配装标价 {total['kit']}，其中消耗或遗失标价 {total['loss']}。"
                       "两项估值均不计现金流。时长按每秒 20 游戏刻折算，不含装配。")
        table(out, "交易 笔数 战备点变化", [(label, self.raid_orders[k]["n"], self.raid_orders[k]["delta"])
              for k, label in RAID_ORDERS.items() if k in self.raid_orders])
        net = total["earned"] + sum(v["delta"] for v in self.raid_orders.values())
        out.append(f"行动奖励 {total['earned']} 战备点（含首撤 {total['bonus']}），"
                   f"合并交易后净变化 {net:+} 战备点。兑换消耗的贡献值只在贡献值流水统计。")

    def enemy_report(self, out):
        if not self.enemies:
            return
        out.extend(["", "## 搜打撤敌人与应对", "",
                    "按玩家出击人次统计，每人对应本局一位首领和两名精英。旧记录和中断回收不进此表。"
                    "靠近指曾进入 12 格范围，隔墙也算。倒下取个人离场时的全队解锁状态，不代表本人击杀。"
                    "点名按每段蓄力的目标计，险情是蓄力结算后未避开、格挡或抵消的伤害尝试，"
                    "包含波及其他目标的情况，不能据此推算实际扣血或命中率。"
                    "靠近后撤离率只看曾靠近者，与装备、路线和队伍有关。"])
        rows = []
        for theme, (bosses, elites) in RAID_ROSTER.items():
            for roles, label in ((bosses, "首领"), (elites, "精英")):
                for key, title in roles.items():
                    c = self.enemies.get(key)
                    if c:
                        rows.append((RAID_THEMES[theme], label, title, c["n"], c["near"],
                                     c["targets"], c["exposed"], c["counters"], c["down"],
                                     rate(c["wins"], c["near"])))
        table(out, "地图 类别 敌人 在场人次 靠近人次 点名次数 险情次数 反制次数 已倒下人次 靠近后撤离率", rows)

    def project_report(self, out, stamp):
        if not (self.phases or self.project_quotes or self.redemptions):
            return

        def utc(hour):
            return stamp(hour * 3600)[:16]

        out.extend(["", "## 项目股", ""])
        if self.phases:
            out.append("观察期内" + "，".join(f"{name} {self.phases[key]} 次"
                                           for key, name in PROJECT_PHASES.items()) + "。")
        if self.preview:
            _, opens, name = self.preview
            out.append(f"最近一次预告为{name}，预定开盘时间为 {utc(opens)} UTC。")
        ids = self.lifecycle.keys() | self.project_quotes.keys()
        if ids:
            out.append(f"\n收到 {self.kinds['project_hour']} 条行情快照。按股票编号列出最近十期的末次记录。"
                       "最近 24 小时和 7 天为滚动分数，不并入常驻公司新增业绩。")
            latest = lambda i: (max(self.lifecycle.get(i, (-1,))[0],
                                    self.project_quotes.get(i, (-1,))[0]), i)
            data = []
            for stock in sorted(ids, key=latest, reverse=True)[:10]:
                state, quote = self.lifecycle.get(stock), self.project_quotes.get(stock)
                name = state[3] if state else quote[-1]
                phase = PROJECT_PHASES[state[4]] if state else "—"
                end = utc(state[2]) if state else "—"
                values = [utc(quote[0]), *quote[1:6]] if quote else ["—"] * 6
                data.append([stock, name, phase, end, *values])
            table(out, "编号 项目 末次阶段 计划或实际清算（UTC） 行情时点（UTC） 近24小时分 近7天分 基本价值 报价 股数", data)
        if self.redemptions:
            r = self.redemptions
            out.append(f"\n自动清算涉及 {len(self.players['project_redemption'])} 人，共 {r['n']} 笔、"
                       f"{r['shares']} 股。分摊毛额 {r['gross']} 点，手续费 {r['fee']} 点，"
                       f"当场到账 {r['paid']} 点，新增待领 {r['pending']} 点。"
                       "自动清算不计主动卖出或上线，钱包只累计实际到账。")

    def performance(self, out):
        p, q = self.perf, self.queue
        out.extend(["", "## 服务端性能", ""])
        if p and p["ticks"]:
            ticks, jobs = p["ticks"], p["jobs"]
            out.append(f"{p['n']} 个采样窗口，共 {ticks} 刻，峰值在线 {p['max_online']} 人。"
                       f"超过 50 毫秒 {p['over_50_ms']} 刻（{rate(p['over_50_ms'], ticks)}），"
                       f"超过 100 毫秒 {p['over_100_ms']} 刻，超过 250 毫秒 {p['over_250_ms']} 刻。")
            rows = []
            for label, key, count in (("整刻", "tick_us", ticks), ("模组刻末回调", "callback_us", ticks),
                                      ("数据库排队", "wait_us", jobs), ("数据库任务", "db_us", jobs)):
                if count:
                    rows.append((label, count, f"{p[key]/count/1000:.3f}", f"{p['max_'+key]/1000:.3f}"))
            table(out, "来源 样本数 均值（毫秒） 峰值（毫秒）", rows)
            out.append(f"数据库任务失败 {p['failures']} 次，拒绝 {p['rejected']} 次。"
                       "刻末回调仅覆盖本模组该段代码，不能据此归因整服卡顿。")
        else:
            out.append(NO_DATA)
        if q:
            out.append(f"\n统计队列快照 {q['n']} 次，最多积压 {q['pending_batches']} 批、{q['pending_keys']} 个待提交键。"
                       f"缓冲已满 {q['full']} 次，恢复日志已满 {q['journal']} 次。")

    def interfaces(self, out):
        out.extend(["", "## 界面使用与等待", ""])
        if self.pages:
            table(out, "服务端发送 原版对话框 专用客户端",
                  [(n, c["vanilla"], c["client"]) for n, c in sorted(self.pages.items())])
            if self.activity_pages:
                out.append(f"其中个人贡献回执发往原版对话框 {self.activity_pages['vanilla']} 次，"
                           f"发往专用客户端 {self.activity_pages['client']} 次。")
        else:
            out.append("服务端页面发送" + NO_DATA)
        table(out, "客户端访问 次数 平均停留（秒） 提取次数 间隔≥100毫秒 最长间隔（毫秒） 提取≥50毫秒",
              [(n, c["n"], f"{c['duration_ms']/1000/c['n']:.2f}", c["frames"], c["gaps_100ms"],
                c["longest_gap_ms"], c["slow_extracts"]) for n, c in ranked(self.visits) if c["n"]])
        rows = []
        for name, counts in sorted(self.waits.items()):
            n = sum(counts.values())
            if n:
                rows.append((name, n, f"{sum(k*v for k,v in counts.items())/n:.1f}", p95(counts), max(counts)))
        table(out, "客户端等待 样本数 平均（毫秒） P95（毫秒） 最长（毫秒）", rows)
        if not rows:
            out.append("\n客户端等待" + NO_DATA)
        table(out, "等待较久的目标页（前五） 样本数 平均（毫秒） 等待≥500毫秒次数",
              [(n, c["n"], f"{c['wait']/c['n']:.1f}", c["slow"])
               for n, c in ranked(self.destinations, "slow")[:5] if c["slow"]])
        if self.kinds["client_ui_decode_error"]:
            out.append(f"\n客户端记录解码异常 {self.kinds['client_ui_decode_error']} 次，记录频率受限。")
        out.append("\n服务端发送量含刷新。原版对话框没有本地计时。专用界面停留含挂机，"
                   "等待只统计 30 秒内配对的操作，包含网络和两端处理时间。长间隔不能单独说明卡顿原因。")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("archives", type=Path, nargs="+", help="本地导出的 ZIP 包")
    parser.add_argument("--out", type=Path, help="输出 Markdown 文件，默认写入标准输出")
    args = parser.parse_args()
    report = Report()
    try:
        if len(args.archives) > 32:
            raise Limit()
        size = 0
        for path in args.archives:
            try:
                if not path.is_file():
                    raise ValueError()
                size += path.stat().st_size
                if size > MAX_BYTES:
                    raise Limit()
                report.archive(path)
            except (OSError, ValueError, RuntimeError, EOFError, zipfile.BadZipFile, zlib.error, struct.error):
                report.stats["broken"] += 1
            report.check()
    except Limit:
        print("输入超过上限，请分批处理。最多 32 包，压缩前后各 512 MiB，150 万行，"
              "4096 个文件或运行批次，5 万名玩家，60 秒。", file=sys.stderr)
        return 2
    try:
        result = report.render()
        if args.out:
            if args.out.exists() and any(p.exists() and args.out.samefile(p) for p in args.archives):
                print("输出文件不能覆盖输入包。", file=sys.stderr)
                return 2
            args.out.write_text(result, encoding="utf-8")
        else:
            sys.stdout.buffer.write(result.encode("utf-8"))
    except (OSError, ValueError):
        print("无法输出报告，请检查输出位置和写入权限。", file=sys.stderr)
        return 2
    return 0 if report.stats["zip"] else 1


if __name__ == "__main__":
    sys.exit(main())
