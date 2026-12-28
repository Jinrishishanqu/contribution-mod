"""Match ARENA_OUTLIER records to G1 pause intervals in a local GameTest folder.

Times use the same JVM wall clock. A coarse end timestamp cannot support subtraction
of every pause, so raw elapsed and the largest overlapping pause are kept separately.
"""

import argparse
import csv
import re
from pathlib import Path


def collect(folder):
    outliers = (folder / "console.log").read_text(encoding="utf8", errors="replace")
    gc = (folder / "pauses.log").read_text(encoding="utf8", errors="replace")
    observations = re.findall(
        r"ARENA_OUTLIER ns=(\d+) epochEndMs=(\d+) gameTick=(\d+) changes=(\d+)", outliers
    )
    pauses = re.findall(
        r"\[(\d+)ms\].*?GC\((\d+)\) Pause (.*?) [\d.]+[KMG]->[\d.]+[KMG]\([^)]+\) ([\d.]+)ms", gc
    )
    if not pauses or "ARENA_RESET_PASS" not in outliers:
        raise ValueError("A successful G1 GameTest with GC logging enabled is required")
    for elapsed, end, tick, changes in observations:
        ms = int(elapsed) / 1e6
        finish = int(end)
        overlap = [
            (float(length), number, reason)
            for when, number, reason, length in pauses
            if finish - ms <= int(when) and int(when) - float(length) <= finish
        ]
        duration, number, reason = max(overlap, default=(0, "", ""))
        yield dict(
            game_tick=int(tick),
            changes=int(changes),
            write_ms=round(ms, 4),
            gc_id=number,
            gc_ms=duration,
            pause=reason,
        )


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("game_test", type=Path)
    parser.add_argument("--out", required=True, type=Path)
    args = parser.parse_args()
    rows = list(collect(args.game_test))
    args.out.parent.mkdir(parents=True, exist_ok=True)
    with args.out.open("w", newline="", encoding="utf8") as stream:
        writer = csv.DictWriter(
            stream,
            fieldnames="game_tick changes write_ms gc_id gc_ms pause".split(),
            lineterminator="\n",
        )
        writer.writeheader()
        writer.writerows(rows)
    print(">=9 ms:", len(rows), "with overlapping pause:", sum(bool(r["gc_id"]) for r in rows))
