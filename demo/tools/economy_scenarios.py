"""Counterfactual wallets over the same observed-action tape. No world, SQL or per-tick work."""
from collections import Counter
from random import Random
import re


START = 20_787  # UTC Monday, aligned with the start of a three-day auction


def hash_code(text):
    """Signed String.hashCode for the ASCII catalog keys."""
    value = 0
    for byte in text.encode("ascii"):
        value = (31 * value + byte) & 0xffffffff
    return value if value < 2**31 else value - 2**32


def read_goals(java, rules):
    text = (java / "task/TaskGoal.java").read_text(encoding="utf8")
    groups = [[], [], []]
    pattern = r'([A-Z_]+)\(\s*"[^"]+",\s*"[^"]+",\s*(\d+),\s*"([^"]+)",\s*(\d+)\)'
    for name, count, rule, code in re.findall(pattern, text):
        key = rule.replace("contribution:", "event/").replace("minecraft:", "")
        assert key in rules
        groups[int(code) // 100 - 1].append((name.lower(), key, int(count)))
    assert list(map(len, groups)) == [11, 13, 9]
    return groups


def affordability(cycle):
    result = {}
    for name, weekdays in (("daily", range(7)), ("mwf", (0, 2, 4)), ("weekend", (5, 6))):
        for bonus in (0, 5):
            cash = streak = 0
            reach = {}
            for day in range(140):
                if day % 7 not in weekdays:
                    streak = 0
                    continue
                cash += cycle[streak % len(cycle)] + bonus
                streak += 1
                for price in (40, 65, 100, 210, 270):
                    if cash >= price:
                        reach.setdefault(price, day + 1)
            result[f"{name}+{bonus}"] = reach
    assert [r[270] for r in result.values()] == [20, 14, 61, 40, 97, 63]
    return result


def run(tape, seed, groups, products, fun, daily=True, jobs=True,
        auction="off", floor=50, stocks=False):
    # One account per role; all policies receive the same income, preferences and attendance.
    cash = [0, 0, 0]
    owned = [set() for _ in cash]
    last = [-14] * 3
    pending = None
    c = Counter()
    lots = {}
    holding = False
    goals = {name: key for group in groups for name, key, _ in group}
    for d, day in enumerate(tape):
        now = START + d
        if d % 3 == 0 and auction != "off":
            offset = now // 3 * 6
            lots = {products[(offset + j) % len(products)]["key"]: [None, 0] for j in range(6)}
            c["lots"] += len(lots)
        prices = {p["key"]: p["price"] for p in products}
        options = [g[(now + slot + turn * (len(g)//2)) % len(g)]
                   for turn in range(2) for slot, g in enumerate(groups)]
        busy = set()
        for i, (income, acts) in enumerate(day):
            cash[i] += income
            c["base"] += income
            if daily and any(acts[key] >= count for _, key, count in options):
                # One qualifying task chosen before work, no second job on the same day.
                cash[i] += 5
                c["daily"] += 5
                busy.add(i)
        if jobs and d % 7 == 0:
            week = d // 7
            owner = (week + 1) % 3
            if day[owner][0] and cash[owner] >= 13:
                cash[owner] -= 13
                c["post"] += 11
                c["fee"] += 2
                pending = (owner, goals[("wiring", "stone", "wheat")[week % 3]], d + 2)
        if pending:
            owner, key, end = pending
            for i, (_, acts) in enumerate(day):
                if i != owner and i not in busy and acts[key] >= 64:
                    cash[i] += 11
                    c["transfer"] += 11
                    pending = None
                    break
            if pending and d == end:
                cash[owner] += 11
                c["returned"] += 11
                pending = None

        # Liquidity stress only: a flat 32-point quote, one four-share lot, next login exit.
        if stocks and day[0][0]:
            if holding:
                cash[0] += 125
                c["sellFee"] += 3
                holding = False
            elif d % 14 == 0 and cash[0] >= 128:
                cash[0] -= 128
                holding = True

        order = [0, 1, 2]
        Random(10000 * seed + d).shuffle(order)
        for i in order:
            if not day[i][0]:
                continue
            if d % 7 == 6:
                price = fun[(d // 7 + i) % len(fun)]
                if cash[i] >= price:
                    cash[i] -= price
                    c["fun"] += price
                    c["items"] += 1
            due = d - last[i] >= 14
            if lots and (due or auction == "extra") and not any(v[0] == i for v in lots.values()):
                # Stable taste for the three days; one bid per visit, one lead per account.
                rng = Random(100000 * seed + 3 * (d // 3) + i)
                for key in rng.sample(list(lots), len(lots)):
                    interested = rng.random() < .25
                    leader, old = lots[key]
                    bid = (old * 101 + 99) // 100 if old else (prices[key] * floor + 99) // 100
                    if not interested or key in owned[i] or bid > cash[i] or bid >= prices[key]:
                        continue
                    if leader is not None:
                        cash[leader] += old
                        c["refund"] += old
                    cash[i] -= bid
                    c["bid"] += bid
                    lots[key] = [i, bid]
                    break
            if due and cash[i] >= 100 and not any(v[0] == i for v in lots.values()):
                key = next(p["key"] for p in products if p["price"] == 100 and p["key"] not in owned[i])
                owned[i].add(key)
                last[i] = d
                cash[i] -= 100
                c["shop"] += 100
        if d % 3 == 2:
            for key, (leader, price) in lots.items():
                if leader is not None:
                    assert key not in owned[leader]
                    owned[leader].add(key)
                    if auction == "replace":
                        last[leader] = d
                    c["wins"] += 1
                    c["won"] += price
                    c["retail"] += prices[key]
            lots.clear()
        escrow = sum(v[1] for v in lots.values())
        assert min(cash) >= 0
        assert c["post"] - c["transfer"] - c["returned"] == (11 if pending else 0)
        assert c["bid"] - c["refund"] == c["won"] + escrow
        assert sum(cash) + escrow + 11 * bool(pending) + 128 * holding == (
            c["base"] + c["daily"] - c["fee"] - c["shop"] - c["fun"] - c["won"] - c["sellFee"])
    assert not lots and not pending
    c.update(cash=sum(cash), locked=128 * holding, unlocks=sum(map(len, owned)))
    return c


def scenarios(tapes, java, catalog, fun, cycle, rules):
    groups = read_goals(java, rules)
    products = sorted(catalog, key=lambda p: (hash_code(p["key"]), p["key"]))
    auction = re.sub(r"\s+", "", (java / "auction/AuctionCatalog.java").read_text(encoding="utf8"))
    for expr in ("SLOTS=6;", "PERIOD=3L*86_400;", "(price+1L)/2", "(price*101L+99)/100"):
        assert expr in auction, expr
    results = {}
    for name, policy in (
        ("shop", dict(daily=False, jobs=False)),
        ("daily", dict(jobs=False)),
        ("jobs", {}),
        ("replace", dict(auction="replace")),
        ("extra", dict(auction="extra")),
        ("floor65", dict(auction="replace", floor=65)),
        ("stocks", dict(auction="replace", stocks=True)),
    ):
        total = Counter()
        for seed, tape in enumerate(tapes):
            total.update(run(tape, seed, groups, products, fun, **policy))
        results[name] = {k: round(v/len(tapes), 2) for k, v in sorted(total.items())}
    return dict(firstDay=affordability(cycle), serverMean=results)
