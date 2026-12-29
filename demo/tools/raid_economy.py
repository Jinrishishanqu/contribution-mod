"""Pair wallet choices against the actual generated inventories and settlement rules.

Run code/run-gradle.ps1 exportRaidEconomy --offline after editing loot/kit definitions.
Each attendance schedule uses common random numbers across price and behavior variants.
Combat odds and human choices are explicit assumptions. No player data or SQL required.
"""

import argparse
import json
import random
import statistics as st
from collections import Counter
from dataclasses import asdict, dataclass, field, replace
from pathlib import Path

from long_economy import DAYS, PLAYERS, ROOT, roster

ROUTES = ROOT / "code/build/reports/raid/routes.txt"
REPORT = ROOT / "demo/reports/raid-fields-economy.json"
NAMES = (
    "patrol",
    "power",
    "core",
    "hunt10",
    "hunt14",
    "dig",
    "guided_patrol",
    "guided_survey",
    "guided_core",
)
# Each of the 65 paid items has at least one representative player. Keep two
# excavation kits, so the single dig paired to the same patrol is sampled enough.
LOADOUTS = tuple(
    tuple(line.split())
    for line in (
        "repel scout bandage sprint",
        "spark runner shield coil",
        "echo firefighter flash veil",
        "rail bulwark blast decoy",
        "pulse spikes flare quiver",
        "forge medic mend ration",
        "frost sandwalk lamp jump",
        "siphon nautilus beacon antidote",
        "anchor ballast salt horn",
        "bloom parasol ward seeker",
        "gale strider updraft mirror",
        "chisel rest screen cutter",
        "firefly reach borer prospect",
        "vigil spikes parry aegis",
        "tow runner vortex zephyr",
        "silence scout borer switch",
        "rain medic still bivouac",
        "wasp rest censer flare",
    )
)


@dataclass(frozen=True)
class Run:
    theme: str
    bonus: int
    primary: tuple
    side: tuple


@dataclass(frozen=True)
class Tables:
    buy: dict
    sale: dict
    kind: dict
    reuse: set
    samples: tuple
    cost: int
    value: int
    first: int
    parts: dict


def load(path=ROUTES):
    buy, sale, kind, reuse = {}, {}, {}, set()
    parts = {}
    samples = tuple([] for _ in NAMES)
    exchange = None
    for line in path.read_text(encoding="utf8").splitlines():
        meta, *extra = line.split(" | ")
        row, *values = meta.split()
        if row == "exchange":
            assert exchange is None
            exchange = tuple(map(int, values))
        elif row == "item":
            if len(values) != 6:
                raise ValueError("Missing part recipes. Run exportRaidEconomy with the current sources.")
            item, typ, price, quote, cooldown, part = values
            assert (typ == "SALVAGE") == (part != "-")
            if part != "-":
                parts[item] = part
            assert item not in buy
            kind[item], buy[item], sale[item] = typ, int(price), int(quote)
            if int(cooldown):
                assert typ == "TOOL"
                reuse.add(item)
        elif row == "run":
            name, bonus, *picked = values
            spare, theme = extra
            route = int(name)
            assert 0 <= route < len(NAMES)
            assert 0 < len(picked) <= (14 if route == 4 else 10)
            assert set(picked + spare.split()) <= set(sale)
            samples[route].append(Run(theme, int(bonus), tuple(picked), tuple(spare.split())))
        else:
            raise ValueError(row)
    assert all(0 <= sale[g] < buy[g] for g in buy if buy[g])
    assert {g for outfit in LOADOUTS for g in outfit} == {g for g in buy if buy[g]}
    for outfit in LOADOUTS:
        assert len(set(outfit)) == 4
        assert tuple(kind[g] for g in outfit) == ("WEAPON", "ARMOR", "TOOL", "TOOL")
    assert len(reuse) == 5 and exchange is not None
    for route, pool in enumerate(samples):
        counts = Counter(row.theme for row in pool)
        assert len(counts) == 8 and set(counts.values()) == {96 * (6 if route >= 6 else 5)}, counts
    for base, mine in zip(samples[0], samples[5], strict=True):
        assert base.bonus == mine.bonus and base.theme == mine.theme
        assert mine.primary[:-1] == base.primary and len(mine.side) == len(base.side) + 1
        assert not Counter(base.side) - Counter(mine.side)
    for a, b in zip(samples[3], samples[4], strict=True):
        assert len(a.primary) == 10 and len(b.primary) == 14
        assert a.theme == b.theme and not Counter(a.primary) - Counter(b.primary)
    assert Counter(parts.values()) == {
        kind: 5 for kind in ("SNARE", "ARROWS", "BYPASS", "DRILL", "SCAN", "PASS")
    }
    return Tables(buy, sale, kind, reuse, samples, *exchange, parts)


@dataclass(frozen=True)
class Trial:
    case: str
    band: str = "mid"
    offset: float = 0
    interest: float = 1
    allow: bool = True
    search: str = "mixed"
    trade: str = "mixed"
    salvage: float = 1
    gear: float = 1
    bonus: float = 1
    guided: float = 0
    save: bool = False
    welcome: int | None = None
    workshop: float = 0
    safety: float = 0


@dataclass
class Player:
    interest: float
    skill: float
    preferred: tuple
    collector: bool
    exchanges: bool
    patience: float
    liquidate: float
    wallet: int = 0
    last_exchange: int = -1
    equipped: set = field(default_factory=set)
    archive: set = field(default_factory=set)
    reserve: int = 0
    funds: int = 0
    runs: int = 0
    first_paid: int = 0
    wins: int = 0
    inflow: int = 0
    expenses: int = 0
    converted: int = 0


def rates(t, trial):
    def scale(g):
        k = t.kind[g]
        if k == "SALVAGE":
            return trial.salvage
        if t.buy[g]:
            return trial.gear
        return 1

    return {g: max(1, round(t.sale[g] * scale(g))) for g in t.sale}


def pct(a, p):
    return sorted(a)[min(len(a) - 1, int(len(a) * p))] if a else 0


def loot(run, cap, chance, order, sale, used):
    # The first pickup is the observed route action. A player can leave sooner
    # or wait to see later items. Side items already spent in the field are absent.
    taken = list(run.primary)
    if chance <= 0:
        return taken
    best = []
    for g in run.side:
        observe, consume = order.random(), order.random()
        if observe < chance and (g not in used or consume >= 0.18):
            best.append(g)
    best.sort(key=sale.__getitem__, reverse=True)
    return taken + best[: max(0, cap - len(taken))]


def route_report(t):
    rows = {}
    for i, pool in enumerate(t.samples):

        def value(run, full):
            items = loot(
                run, 14 if i == 4 else 10, 1 if full else 0, random.Random(1), t.sale, set()
            )
            return run.bonus + sum(t.sale[g] for g in items)

        primary = [value(run, False) for run in pool]
        seen = [value(run, True) for run in pool]
        rows[NAMES[i]] = dict(
            count=len(pool),
            first=round(st.mean(primary), 1),
            all=round(st.mean(seen), 1),
            all_p90=pct(seen, 0.90),
            options=round(st.mean(len(run.primary) + len(run.side) for run in pool), 2),
        )
    delta = rows["dig"]["all"] - rows["patrol"]["all"]
    return rows, dict(
        cost=t.buy["borer"],
        added_if_sold=round(delta, 1),
        break_even=round(t.buy["borer"] / delta, 4),
    )


def way_back(run, parts, prices):
    # A trip back to the exit after all primary pickups. Do not assume a seam, ammo deficit,
    # unopened terminal or nearby scan target. Never sell a used part or fill its slot again.
    return min(
        (g for g in run.primary if parts.get(g) in {"SNARE", "PASS"}),
        key=prices.__getitem__,
        default=None,
    )


def replay(seed, case, t):
    if not (0 <= case.workshop <= 1 and 0 <= case.safety <= 1 and (case.workshop or not case.safety)):
        raise ValueError("Invalid chance of using one part on the way back or its assumed benefit.")
    sale = rates(t, case)
    buy = t.buy
    # Choices within one cache never perturb future player attendance, extraction or death rolls.
    rng = random.Random(seed + 942201)
    players = [
        Player(
            rng.uniform(0.18, 0.75),
            rng.uniform(-0.07, 0.065),
            rng.choice(LOADOUTS),
            rng.random() < 0.48,
            rng.random() < 0.55,
            rng.uniform(0.33, 0.89),
            rng.uniform(0.55, 0.97),
        )
        for _ in range(PLAYERS)
    ]
    consumable = {g for g, k in t.kind.items() if k == "TOOL"} - t.reuse
    activity = list(roster(seed, case.band, DAYS))
    stats = Counter()
    for day, online in enumerate(activity):
        for i in online:
            p = players[i]
            if rng.random() < 0.68:
                p.funds += 1
            if rng.random() >= p.interest * case.interest:
                continue
            for _ in range(1 + int(rng.random() < 0.55) + int(rng.random() < 0.18)):
                exchange, path, roll, first, second, mode, attempt = (
                    rng.random() for _ in range(7)
                )
                index = rng.randrange(len(t.samples[0]))
                loot_seed = rng.getrandbits(40)
                week = day // 7
                if (
                    case.allow
                    and p.exchanges
                    and exchange < 0.48
                    and p.funds >= t.cost
                    and week != p.last_exchange
                    and p.wallet < 200
                    and len(p.equipped) < 2
                ):
                    p.funds -= t.cost
                    p.wallet += t.value
                    p.converted += t.value
                    p.last_exchange = week
                    stats["exchanges"] += 1
                preferred = p.preferred
                # Sell reserves only when short for a desired purchase. Collected relics stay.
                for item in preferred:
                    if (
                        case.save
                        and item in preferred[2:]
                        and not p.first_paid
                        and p.equipped.isdisjoint(preferred[:2])
                    ):
                        break
                    if item in p.equipped:
                        continue
                    if p.wallet < buy[item] and p.reserve:
                        p.wallet += p.reserve
                        p.inflow += p.reserve
                        stats["sold"] += p.reserve
                        p.reserve = 0
                    if p.wallet >= buy[item]:
                        p.wallet -= buy[item]
                        p.expenses += buy[item]
                        p.equipped.add(item)
                assert p.wallet >= 0 and p.equipped <= set(preferred)
                if preferred[0] in p.equipped or preferred[1] in p.equipped:
                    stats["paid"] += 1
                    if not p.first_paid:
                        p.first_paid = p.runs + 1
                if p.runs < 4:
                    route = 0 if path < 0.65 else 1 if path < 0.96 else 2
                else:
                    route = 0 if path < 0.29 else 1 if path < 0.81 else 2 if path < 0.97 else 3
                p.runs += 1
                stats["runs"] += 1
                chance = (
                    (0.80, 0.56, 0.36, 0.28)[route]
                    + p.skill
                    + case.offset
                    + min(p.runs / 300, 0.055)
                )
                chance += sum(
                    amount
                    for g, amount in zip(preferred, (0.045, 0.055, 0.025, 0.020))
                    if g in p.equipped
                )
                chance += -0.125 if mode < 0.16 else 0.04 if mode < 0.4 else 0
                cap = 14 if "scout" in p.equipped else 10
                if route == 3 and cap == 14:
                    route = 4
                dig = route == 0 and "borer" in p.equipped and attempt < 0.78
                if dig:
                    route = 5
                    stats["dig"] += 1
                if case.guided and not dig and route in (0, 1, 2):
                    choices = random.Random(loot_seed + 931)
                    if choices.random() < case.guided:
                        route += 6
                        index = choices.randrange(len(t.samples[route]))
                run = t.samples[route][index]
                spent_part = None
                if case.workshop:
                    candidate = way_back(run, t.parts, sale)
                    if candidate:
                        stats["opportunities"] += 1
                        # Do not condition this choice on the survival roll. The rate includes
                        # both reaching the last leg and deciding to consume the item there.
                        if random.Random(loot_seed ^ 0xAB17).random() < case.workshop:
                            spent_part = candidate
                            stats["workshop"] += 1
                            stats["salvage_cost"] += sale[candidate]
                            before = min(0.96, max(0.10, chance))
                            chance = min(0.96, before + case.safety)
                            stats["saved"] += int(before < roll <= chance)
                if roll > min(0.96, max(0.10, chance)):
                    stats["lost"] += sum(buy[g] for g in p.equipped)
                    p.equipped.clear()
                    continue
                for g, u, cutoff in zip(preferred[2:], (first, second), (0.71, 0.53)):
                    if g in consumable and (dig if g == "borer" else u < cutoff):
                        p.equipped.discard(g)
                welcome = t.first if case.welcome is None else case.welcome
                intake = round(run.bonus * case.bonus) + (welcome if not p.wins else 0)
                stats["actions"] += intake
                p.wins += 1
                fraction = {"rush": 0, "mixed": p.patience, "all": 1}[case.search]
                rng_items = random.Random(loot_seed)
                goods = loot(run, cap, fraction, rng_items, sale, consumable)
                assert len(goods) <= cap
                returning = len(goods) - int(spent_part is not None)
                stats["items"] += returning
                stats["wins"] += 1
                stats["full"] += int(returning == cap)
                for g in goods:
                    if g == spent_part:
                        # Preserve all later mixed-sale decisions between the paired policies.
                        if case.trade != "all":
                            rng_items.random()
                        stats["used_on_wins"] += 1
                        stats["forgone_value"] += sale[g]
                        spent_part = None
                        continue
                    if t.kind[g] == "RELIC" and p.collector and g not in p.archive:
                        p.archive.add(g)
                        stats["collected"] += 1
                    elif g in preferred and g not in p.equipped:
                        # Equipment can be carried home, then explicitly equipped next round.
                        p.equipped.add(g)
                        stats["kept"] += 1
                    elif case.trade == "all" or rng_items.random() < p.liquidate:
                        intake += sale[g]
                        stats["sold"] += sale[g]
                    else:
                        p.reserve += sale[g]
                assert spent_part is None
                p.wallet += intake
                p.inflow += intake
    income = sum(p.inflow for p in players)
    exchanged = stats["exchanges"] * t.value
    spent = sum(p.expenses for p in players)
    assert income == stats["sold"] + stats["actions"]
    assert all(
        p.wallet == p.inflow + p.converted - p.expenses and p.wallet >= 0 and p.reserve >= 0
        for p in players
    )
    net = income + exchanged - spent
    assert net == sum(p.wallet for p in players)
    regular = [p.wallet for p in players if p.runs >= 35]
    reserves = sum(p.reserve for p in players)
    n = stats["runs"]

    def uniques(span):
        return st.mean(
            len(set().union(*activity[k : k + span]))
            for k in range(0, len(activity) - span + 1, span)
        )

    return dict(
        dau=uniques(1),
        wau=uniques(7),
        mau28=uniques(28),
        runs=n,
        success=stats["wins"] / n,
        paid=stats["paid"] / n,
        items=stats["items"] / stats["wins"],
        full=stats["full"] / stats["wins"],
        kept=stats["kept"],
        collected=stats["collected"],
        paid_in_5=st.mean(0 < p.first_paid <= 5 for p in players if p.runs >= 5),
        game_in=income,
        actions=stats["actions"],
        sales=stats["sold"],
        from_exchange=exchanged,
        spent=spent,
        per_run=net / n,
        net=net,
        sink=spent / (income + exchanged),
        contribution=stats["exchanges"] * t.cost,
        reserves=reserves,
        liquid_per_run=(net + reserves) / n,
        regular_p50=pct(regular, 0.5),
        regular_p90=pct(regular, 0.9),
        richest=max(p.wallet for p in players),
        regular_count=len(regular),
        lost_value=stats["lost"],
        dig=stats["dig"],
        eligible=stats["opportunities"],
        workshop_uses=stats["workshop"],
        salvage_cost=stats["salvage_cost"],
        used_on_wins=stats["used_on_wins"],
        forgone_value=stats["forgone_value"],
        direct_saves=stats["saved"],
    )


def trials():
    return [
        Trial("mixed"),
        Trial("primary", search="rush"),
        Trial("long-search", search="all", trade="all"),
        Trial("low", band="low", interest=0.75),
        Trial("high", band="high", interest=1.15),
        Trial("hard", offset=-0.15),
        Trial("easy", offset=0.15),
        Trial("no-exchange", allow=False),
        Trial("short-objectives", guided=0.45),
        Trial("guides-only", guided=1),
        Trial("guides-and-harder", offset=-0.15, guided=0.45),
        Trial("save-first", save=True),
        Trial("common-minus-15", salvage=0.85),
        Trial("gear-minus-25", gear=0.75),
        Trial("reward-minus-35", bonus=0.65),
        Trial("on-return-0", workshop=0.5),
        Trial("on-return-3", workshop=0.5, safety=0.03),
        Trial("on-return-8", workshop=0.5, safety=0.08),
        Trial("on-return-15", workshop=0.5, safety=0.15),
    ]


def starters():
    return [
        Trial(label, guided=guide, offset=offset, save=save, welcome=welcome)
        for label, guide, offset in (
            ("mixed", 0, 0),
            ("guides-and-harder", 0.45, -0.15),
            ("guides-only", 1, 0),
        )
        for save in (False, True)
        for welcome in (120, 160, 200)
    ]


def reference(t):
    preset = json.loads(Path(__file__).with_name("raid_reference.json").read_text(encoding="utf8"))
    assert preset["sale"].keys() <= t.sale.keys() and preset["prices"].keys() <= t.buy.keys()
    return replace(
        t, sale=t.sale | preset["sale"], buy=t.buy | preset["prices"], first=preset["first"]
    )


def compare(case, current, reference):
    # Pair each run by seed and scenario against the SAME strategy, not against mixed behavior.
    assert all(a["runs"] == b["runs"] for a, b in zip(current, reference, strict=True))
    metrics = {}
    for k in ("success", "paid_in_5", "per_run", "liquid_per_run", "sink", "regular_p90"):
        a = [row[k] for row in current]
        b = [row[k] for row in reference]
        delta = [x - y for x, y in zip(a, b, strict=True)]
        metrics[k] = dict(
            old=round(st.mean(b), 4),
            new=round(st.mean(a), 4),
            delta=round(st.mean(delta), 4),
            p10=round(pct(delta, 0.10), 4),
            p90=round(pct(delta, 0.90), 4),
        )
    return dict(case=case.case, metrics=metrics)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--seeds", type=int, default=16)
    parser.add_argument("--out", type=Path, default=REPORT)
    parser.add_argument(
        "--starters",
        action="store_true",
        help="Pair first-extract and saving scenarios, requires --out.",
    )
    parser.add_argument(
        "--compare",
        type=Path,
        help="Optional paired price sensitivity output, using the same attendance and encounter rolls.",
    )
    args = parser.parse_args()
    if args.compare and (args.starters or args.compare.resolve() == args.out.resolve()):
        parser.error("separate --compare from --out and --starters")
    if args.starters and args.out == REPORT:
        parser.error("please provide --out for --starters")
    if args.seeds < 1:
        parser.error("at least one seed required")
    t = load()
    routes, mine = route_report(t)
    print("Route means", routes, mine)
    rows = []
    paired = []
    if args.compare:
        old = reference(t)
        comparison = []
    for case in starters() if args.starters else trials():
        samples = [replay(20341 + n, case, t) for n in range(args.seeds)]
        avg = {k: round(st.mean(s[k] for s in samples), 4) for k in samples[0]}
        if args.compare:
            original = [replay(20341 + n, case, old) for n in range(args.seeds)]
            comparison.append(compare(case, samples, original))
        if not paired:
            paired = samples
        if case.workshop:
            assert all(a["runs"] == b["runs"] for a, b in zip(samples, paired, strict=True))
        delta = [a["liquid_per_run"] - b["liquid_per_run"] for a, b in zip(samples, paired)]
        rows.append(
            dict(
                **asdict(case),
                **avg,
                paired_mean=round(st.mean(delta), 4),
                paired_p10=round(pct(delta, 0.10), 2),
                paired_p90=round(pct(delta, 0.90), 2)
            )
        )
        print(
            case.case,
            *[
                round(avg[k], 3)
                for k in (
                    "success",
                    "paid",
                    "paid_in_5",
                    "sink",
                    "per_run",
                    "liquid_per_run",
                    "regular_p90",
                )
            ],
            flush=True
        )
    payload = dict(
        players=PLAYERS,
        days=DAYS,
        seeds=args.seeds,
        first_seed=20341,
        exchange=[t.cost, t.value],
        first_extraction=t.first,
        paid_goods=sum(v > 0 for v in t.buy.values()),
        reusable=sorted(t.reuse),
        route_samples=routes,
        mining=mine,
        scenarios=rows,
    )
    if args.compare:
        args.compare.parent.mkdir(exist_ok=True, parents=True)
        args.compare.write_text(
            json.dumps(
                dict(seeds=args.seeds, first_seed=20341, scenarios=comparison),
                ensure_ascii=False,
                indent=2,
            )
            + "\n",
            encoding="utf8",
        )
    args.out.parent.mkdir(exist_ok=True, parents=True)
    args.out.write_text(json.dumps(payload, indent=2, ensure_ascii=False) + "\n", encoding="utf8")


if __name__ == "__main__":
    main()
