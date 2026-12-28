"""Read finite-supply trials from exportRaidSquads. No server access, no assumed survival odds."""

import argparse
import csv
import json
import random
from collections import Counter
from pathlib import Path
from statistics import mean

from long_economy import DAYS, PLAYERS, ROOT, roster

THEMES = ("DEPOT", "FROST", "FORGE", "GROVE", "DUNE", "REEF", "BLOOM", "ARCHIVE")
MAPS_PER_THEME = 96
SAMPLES = ROOT / "code/build/reports/raid/squads.csv"
REPORT = ROOT / "demo/reports/raid-fields-squads.json"


def load(path):
    samples = {size: [] for size in range(1, 7)}
    ids = set()
    with path.open(encoding="utf-8", newline="") as f:
        for row in csv.DictReader(f):
            theme = row.pop("theme")
            d = {k: int(v) for k, v in row.items()}
            size = d["size"]
            key = theme, d["sample"], size
            assert key not in ids and theme in THEMES
            ids.add(key)
            assert 0 < d["targets"] <= size and 0 < d["served"] <= size
            assert 0 <= d["redirects"] < size and d["group_core"] > 0
            if size == 1:
                assert d["solo_core"] == d["group_core"]
            samples[size].append(d)
    expected = {
        (theme, index, size)
        for theme in THEMES
        for index in range(MAPS_PER_THEME)
        for size in samples
    }
    assert (
        ids == expected
    ), f"Missing {len(expected - ids)} trials, unexpected {len(ids - expected)}"
    return samples


def grouped(size, data):
    avg = {key: mean(d[key] for d in data) for key in data[0]}
    return dict(
        size=size,
        samples=len(data),
        initial_targets=avg["targets"],
        one_item=avg["served"] / size,
        retargets=avg["redirects"] / size,
        approach_blocks=avg["travel_dm"] / 10 / size,
        patrol_sale=avg["patrol"] / size,
        private_core=avg["solo_core"],
        shared_core=avg["group_core"] / size,
        share=avg["group_core"] / (avg["solo_core"] * size),
    )


def attendance(seed, band, overlap, samples):
    """One opportunity per interested player per day. Only co-present players group up."""
    preferences = random.Random(seed + 9521)
    rng = random.Random(seed + 43493)
    valuation = random.Random(seed + 71553)
    interest = [preferences.uniform(0.18, 0.75) for _ in range(PLAYERS)]
    stats = Counter()
    for online in roster(seed, band, DAYS):
        active, together = [], []
        for player in sorted(online):
            decision, availability = rng.random(), rng.random()
            if decision >= interest[player]:
                continue
            if availability < overlap:
                together.append(player)
            else:
                active.append(1)
        for i in range(0, len(together), 6):
            active.append(len(together[i : i + 6]))
        for size in active:
            observation = valuation.choice(samples[size])
            stats["runs"] += size
            stats["grouped"] += size if size > 1 else 0
            stats["together"] += observation["group_core"]
            stats["alone"] += observation["solo_core"] * size
            stats["reroute"] += observation["redirects"]
            stats["unserved"] += size - observation["served"]
    assert stats["runs"] > 0 and stats["alone"] > 0
    return stats


def tidy(row):
    return {k: round(v, 5) if type(v) is float else v for k, v in row.items()}


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--samples", type=Path, default=SAMPLES)
    parser.add_argument("--out", type=Path, default=REPORT)
    args = parser.parse_args()
    data = load(args.samples)
    sizes = [tidy(grouped(size, pool)) for size, pool in data.items()]
    for row in sizes:
        print(
            *(
                row[k]
                for k in (
                    "size",
                    "initial_targets",
                    "one_item",
                    "retargets",
                    "approach_blocks",
                    "patrol_sale",
                    "shared_core",
                    "share",
                )
            )
        )
    scenarios = []
    for band in ("low", "mid", "high"):
        for overlap in (0.25, 0.60, 0.95):
            stats = Counter()
            for seed in range(20341, 20357):
                stats.update(attendance(seed, band, overlap, data))
            runs = stats["runs"]
            scenarios.append(
                tidy(
                    dict(
                        band=band,
                        overlap=overlap,
                        runs=runs,
                        grouped=stats["grouped"] / runs,
                        share=stats["together"] / stats["alone"],
                        redirects=stats["reroute"] / runs,
                        unserved=stats["unserved"] / runs,
                    )
                )
            )
    print("Mid attendance, 60% availability", scenarios[4])
    report = dict(
        seeds=16,
        first_seed=20341,
        players=PLAYERS,
        days=DAYS,
        notes="Controlled successful runs. Patrol and core represent alternative objectives. "
        "No kills, first-exit bonuses, purchases, pathfinding or death. "
        "Distances model direct approaches to the first cache, not measured play time.",
        sizes=sizes,
        attendance=scenarios,
    )
    args.out.parent.mkdir(parents=True, exist_ok=True)
    args.out.write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")


if __name__ == "__main__":
    main()
