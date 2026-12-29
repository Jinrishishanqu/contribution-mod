"""Server tick attribution for isolated encounters, opt in with counters.py --timings."""

import argparse
import csv
import json
import math
import re
import subprocess as sp
from pathlib import Path
from zipfile import ZipFile

from lab import ENC, HERE, JAVA, log, s


def install(sd, runtime):
    folder = sd.parent / "timings-classes"
    args = sd.parent / "timings.args"
    folder.mkdir()
    s.java_args(
        args,
        [
            "-proc:none", "-encoding", "UTF-8", "-cp", runtime["server"],
            "-d", folder, HERE / "ArenaTimings.java", HERE / "TimingMixins.java",
        ],
        "utf-8",
    )
    sp.run([JAVA / "bin/javac.exe", "@" + str(args)], check=True, creationflags=sp.CREATE_NO_WINDOW)
    mods = sd / "mods"
    mods.mkdir(exist_ok=True)
    with ZipFile(mods / "timings-lab.jar", "w") as out:
        out.writestr("fabric.mod.json", json.dumps(dict(
            schemaVersion=1, id="raid_lab_timings", version="1.0.0",
            environment="server", mixins=["timings.mixins.json"],
        )))
        out.writestr("timings.mixins.json", json.dumps(dict(
            required=True, package="smoke.timing", compatibilityLevel="JAVA_25",
            mixins=[
                "TickTiming", "EngineTiming", "PrintTiming", "GuardTiming", "CastTiming",
                "PlayerSaveTiming", "ChunkSaveTiming", "EntitySaveTiming", "MetadataTiming", "LevelFileTiming",
            ],
            injectors=dict(defaultRequire=1),
        )))
        for file in folder.rglob("*.class"):
            out.write(file, file.relative_to(folder).as_posix())
    run = sd / "run.args"
    original = run.read_text(encoding=ENC)
    run.write_text("-Xlog:gc,safepoint:file=pauses.log:timemillis,uptime,level,tags\n" + original,
                   encoding=ENC)


def stats(ns):
    values = sorted(ns)
    if not values:
        return {"ticks": 0}

    def at(fraction):
        return round(values[math.ceil(len(values) * fraction) - 1] / 1e6, 5)

    return dict(ticks=len(values), p50=at(.50), p95=at(.95), p99=at(.99), maximum=at(1),
                over_50ms=sum(x > 50_000_000 for x in values),
                over_100ms=sum(x > 100_000_000 for x in values))


def analyze(sd, emit=True):
    with (sd / "tick-samples.csv").open(encoding="utf8") as stream:
        samples = [{k: int(v) for k, v in row.items()} for row in csv.DictReader(stream)]
    assert 0 < len(samples) < 36_000, "empty or truncated probe"
    pauses = re.findall(r"\[(\d+)ms\].*?GC\(\d+\) Pause .*? ([\d.]+)ms", log(sd / "pauses.log"))
    gc = [(int(end), float(ms)) for end, ms in pauses]
    active = [r for r in samples if r["guards_ns"]]
    printed = [r for r in samples if r["print_ns"]]
    spells = [r for r in active if r["casts"] or r["volleys"]]
    assert active and printed and spells
    assert all(r["tick_ns"] >= r["engine_ns"] >= r["guards_ns"] + r["print_ns"]
               for r in samples)
    series = {
        "server_tick": (samples, "tick_ns"),
        "autosave": ([r for r in samples if r.get("autosave_ns")], "autosave_ns"),
        "active_non_save": ([r for r in active if not r.get("autosave_ns")], "tick_ns"),
        "during_build": (printed, "print_ns"),
        "active_tick": (active, "tick_ns"),
        "active_engine": (active, "engine_ns"),
        "active_guards": (active, "guards_ns"),
        "casting_guards": (spells, "guards_ns"),
        "active_tick_spacing": (active, "interval_ns"),
    }
    report = {label: stats(r[key] for r in rows) for label, (rows, key) in series.items()}
    report["casts"] = sum(r["casts"] for r in active)
    report["releases"] = sum(r["volleys"] for r in active)
    report["gc"] = stats(round(ms * 1e6) for _, ms in gc)
    for category in ("tick_ns", "guards_ns", "interval_ns", "engine_ns", "print_ns"):
        row = max(samples if category != "guards_ns" else active, key=lambda r: r[category])
        end = row["end_ms"]
        # Spacing is start to start. Use the current tick only for work measurements.
        if category == "interval_ns":
            end -= row["tick_ns"] / 1e6
        start = end - row[category] / 1e6
        overlap = max((ms for last, ms in gc if last >= start and last - ms <= end), default=0)
        report["worst_" + category[:-3]] = {
            **{k[:-3]: round(v / 1e6, 5) for k, v in row.items() if k.endswith("_ns") and k != "cpu_ns"},
            "tick_index": row["tick"], "max_overlapping_gc": overlap,
        }
    report["save_samples"] = [
        {**{k[:-3]: round(v / 1e6, 5) for k, v in row.items() if k.endswith("_ns")},
         "tick_index": row["tick"]} for row in samples if row.get("autosave_ns")
    ]
    if emit:
        print("TIMINGS PASS", json.dumps(report, ensure_ascii=False), flush=True)
    return report


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("server", type=Path)
    args = parser.parse_args()
    analyze(args.server)
