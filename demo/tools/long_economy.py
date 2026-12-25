"""Synthetic accepted game actions for the linked economy lab. No player data required."""
import argparse
import importlib
import json
import random
import statistics
import subprocess
from collections import Counter, defaultdict
from pathlib import Path

from economy_scenarios import START, read_goals
from work_sessions import Projects, WORK

model = importlib.import_module("evaluate-contribution")
ROOT = model.ROOT
OUTPUT = ROOT / "outputs/daily-study/economy"
PLAYERS = 84
DAYS = 728
ROLES = ("红石工程", "建筑", "掘进", "探索", "下界采矿", "轻度协作", "农业", "石层采钻")
BANDS = {"low": (4, 6, 2), "mid": (5, 7, 3), "high": (6, 7, 3), "stable": (5, 7, 3)}
GOALS = read_goals(model.JAVA, model.RULES)
ACTIONS = {key for profiles in WORK.values() for _, profile in profiles for key in profile}
assert ACTIONS <= set(model.RULES)
assert {key for group in GOALS for _, key, _ in group} <= ACTIONS
assert len(model.FUN) == 12
assert START % 3 == 0 and (START - 4) % 7 == 0


def roster(seed, band, days):
    """A small regular group, slower churn among regulars, and rotating occasional visitors."""
    rng = random.Random(seed)
    target, base, extras = BANDS[band]
    pool_size = 21 if band=="stable" else PLAYERS
    order = list(range(pool_size))
    rng.shuffle(order)
    cursor = 0
    for week in range(days // 7):
        if week and week % 8 == 0:
            i, j = rng.randrange(2, base), rng.randrange(base, pool_size)
            order[i], order[j] = order[j], order[i]
        regular = order[:base]
        count = extras + int(band not in ("mid","stable") and week % 3 == 1)
        visitors = [order[base + (cursor + x) % (pool_size - base)] for x in range(count)]
        cursor += count
        bank = regular + visitors
        seats = [max(3, target + change) for change in [-1, 0, -1, 0, 0, 1, 1]]
        # Ensure even occasional members log in. Weekends favour longer sessions.
        rows = [set() for _ in seats]
        for player in rng.sample(bank, len(bank)):
            day = rng.choice([i for i in range(7) if len(rows[i]) < seats[i]])
            rows[day].add(player)
        for day, row in enumerate(rows):
            while len(row) < seats[day]:
                row.add(rng.choices(bank, weights=[8, 7] + [3]*(base-2) + [1]*count)[0])
            yield sorted(row)


def activity(seed, band, days):
    rng = random.Random(seed + 9100)
    roles = [rng.choice(ROLES) for _ in range(PLAYERS)]
    players = [dict(role=role, afk=rng.uniform(.05, .45), invest=rng.random() < .31,
                    collector=rng.random() < .3, taste=rng.random()) for role in roles]
    groups = [defaultdict(int) for _ in roles]
    units = [0]*PLAYERS
    projects = Projects(seed)
    timing = random.Random(seed + 22110)
    history, tape = [], []
    for d, active in enumerate(roster(seed, band, days)):
        day = []
        work = defaultdict(list)
        event = d % 28 == 26
        for i in active:
            p = players[i]
            short = rng.random() < .075
            role = ("挂机" if short or rng.random() < p["afk"] else
                    "建筑" if event else p["role"] if rng.random() < .63 else rng.choice(ROLES))
            minutes = (rng.randint(2, 9) if short else rng.randint(20, 280) if role == "挂机"
                       else rng.choice([20, 40, 65, 95, 140, 205]) + (30 if d % 7 > 4 else 0))
            # UTC hours 01..15, local times 09..23. No overlap between local sign-in days.
            start = min(rng.choice([1, 4, 7, 10, 11, 12, 12, 13]), 16-(minutes+59)//60)
            profile = projects.select(i, d, role)
            # A planned duration bucket, noisy relative to actual time. Late readers miss earlier work.
            estimate = max(15, round(minutes * timing.uniform(.55, 1.65) / 15) * 15)
            plan = {k: round(v * estimate / 120) for k,v in profile.items()}
            delay = timing.choice([1, 1, 1, 3, 5, 10, 20, 30])
            accepted, after = Counter(), Counter()
            spent = defaultdict(int)
            sessions = []
            for h in range((minutes+59)//60):
                scale = min(60, minutes-60*h)/60 * rng.uniform(.18, .85)
                actions = {k: int(v*scale) for k, v in profile.items()}
                if role != "挂机" and rng.random() < .32:
                    actions["mine/stone"] = actions.get("mine/stone", 0) + rng.randint(2, 130)
                duration = min(60, minutes - 60*h)
                remaining = min(duration, max(0, 60*h + duration - delay))
                after.update({k: (n*remaining)//duration for k,n in actions.items()})
                accepted.update(actions)
                batches = model.score(actions, 2, spent, groups[i])
                firms = Counter()
                for b, batch in enumerate(batches):
                    firms.update(batch)
                    work[3*(start+h)+b].append((i, batch))
                sessions.append({k: min(20000,v) for k,v in firms.items() if v})
            day.append(dict(i=i, role=role, minutes=minutes, start=start, actions=dict(accepted),
                            plan=plan, after=dict(after), delay=delay,
                            sessions=sessions, bonus=0, raw=0))
        by_id = {entry["i"]:entry for entry in day}
        for _, entries in sorted(work.items()):
            totals = Counter()
            sectors = {}
            for i, batch in entries:
                sums = Counter()
                for k,v in batch.items():
                    sums[model.SECTOR[k]] += v
                    by_id[i]["raw"] += v
                totals.update({k:min(20000,v) for k,v in sums.items()})
                sectors[i] = sums
            if max(totals.values(), default=0) >= 2000:
                if len(history) == 6:
                    for sector in model.FIRMS:
                        if sum(prev[sector] for prev in history) < 2000:
                            for i, sums in sectors.items():
                                by_id[i]["bonus"] += min(8000,sums[sector])//4
                history = (history+[totals])[-6:]
        for entry in day:
            i = entry["i"]
            entry["payout"], units[i] = divmod(units[i]+entry["raw"]+entry["bonus"], 20000)
        tape.append(sorted(day, key=lambda s:s["start"]))
    sizes = {}
    for window in (1, 7, 30):
        vals = [len({r["i"] for day in tape[k:k+window] for r in day}) for k in range(days-window+1)]
        sizes[window] = [round(statistics.mean(vals),2), min(vals), max(vals)]
    return dict(seed=seed,band=band,players=players,days=tape,activity=sizes,epoch=START,
                cycle=model.CYCLE,minimum=model.MINIMUM,fun=model.FUN,goals=GOALS)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--seeds",type=int,default=10)
    parser.add_argument("--days",type=int,default=DAYS)
    args = parser.parse_args()
    assert args.days >= 35 and args.days % 7 == 0 and args.seeds >= 1
    OUTPUT.mkdir(exist_ok=True,parents=True)
    results = []
    for band in BANDS:
        for n in range(args.seeds):
            seed = 61001 + n
            data = activity(seed, band, args.days)
            assert 4 <= data["activity"][1][0] <= 6
            print(band, seed, data["activity"],flush=True)
            fname = OUTPUT/f"{band}-{seed}.json"
            fname.write_text(json.dumps(data,ensure_ascii=False,separators=(",",":")),encoding="utf8")
            modes = ["base","old","noAuction","noStock","save","collect","event","mature",
                     "three","half","four","paged","quiet","keen"] if band=="mid" else ["base","three"]
            report = subprocess.run(["node",str(Path(__file__).with_name("long-wallet.cjs")),str(fname),*modes],
                                    check=True,capture_output=False,stdout=subprocess.PIPE,encoding="utf8")
            results.extend(json.loads(report.stdout))
    (OUTPUT/"results.json").write_text(json.dumps(results,ensure_ascii=False,indent=2),encoding="utf8")


if __name__ == "__main__":
    main()
