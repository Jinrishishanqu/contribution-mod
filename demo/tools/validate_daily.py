"""Holdout seeds to isolate start-time and material-mix assumptions. No production changes."""
import json
import subprocess
from pathlib import Path
from statistics import mean

from long_economy import activity, DAYS, OUTPUT, WORK


def holdout(seed, scenario, out):
    # Preserve original draw counts, roster and role selection. Re-score all work if materials change.
    if scenario == "stone":
        original = WORK["建筑"]
        try:
            WORK["建筑"] = [(1, {"place/stone":1350, "place/oak_slab":400, "mine/stone":250})]
            data = activity(seed, "mid", DAYS)
        finally:
            WORK["建筑"] = original
    else:
        data = activity(seed, "mid", DAYS)
    if scenario in ("early", "late"):
        for visits in data["days"]:
            for v in visits:
                minutes = v["minutes"]
                delay = 1 if scenario == "early" else 20
                v["delay"] = delay
                # Uniform throughput within a visit for both timing extremes.
                v["after"] = {k:n*max(0,minutes-delay)//minutes for k,n in v["actions"].items()}
    path = out / f"{scenario}-{seed}.json"
    path.write_text(json.dumps(data, ensure_ascii=False, separators=(",", ":")), encoding="utf8")
    script = Path(__file__).with_name("long-wallet.cjs")
    rows = json.loads(subprocess.check_output(["node", str(script), str(path), "three", "base"],
                                               encoding="utf8"))
    for r in rows:
        assert r["cash"] + r["locked"] == r["issued"] - r["sunk"] + r["market"]
    a, b = rows
    assert b["dailyStats"]["matched"] >= a["dailyStats"]["matched"]
    assert b["issued"] - a["issued"] == 5*(b["dailyStats"]["done"] - a["dailyStats"]["done"])
    return rows


def main():
    out = OUTPUT.parent / "holdout"
    out.mkdir(parents=True, exist_ok=True)
    summary = {}
    for scenario in ("mixed", "early", "late", "stone"):
        rows = [holdout(seed, scenario, out) for seed in range(82001,82006)]
        (out / f"results-{scenario}.json").write_text(
            json.dumps(rows, ensure_ascii=False, indent=2), encoding="utf8")
        diff = [b["dailyStats"]["done"] - a["dailyStats"]["done"] for a,b in rows]
        stats = {field: [round(mean(pair[col]["dailyStats"][field] for pair in rows),2)
                         for col in range(2)] for field in ("done", "failed", "late", "matched")}
        stats["paired"] = [min(diff), mean(diff), max(diff), sum(n>0 for n in diff)]
        summary[scenario] = stats
        print(scenario, stats, flush=True)
    assert summary["early"]["matched"] == summary["late"]["matched"] == summary["mixed"]["matched"]
    assert all(a >= b for a, b in zip(summary["early"]["done"], summary["late"]["done"]))
    (out/"summary.json").write_text(json.dumps(summary, indent=2), encoding="utf8")


if __name__ == "__main__":
    main()
