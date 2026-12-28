"""Survey two distinct stations via vanilla chests, with a client resource pack.
Only the walk between the observed compass targets is skipped, using server tp.
"""

import argparse
import time
from pathlib import Path

from lab import check_receipts, client, command, log, prepare, server, stage
from landings import arrival
from search import close, opened, settle
from workshop import Trial


def run(back, c):
    steps = Trial(back, c)
    steps.start()
    c.interval = 0.10
    c.input("command raid")
    c.visible("集结大厅", 20)
    steps.pick("地图", "地图选择")
    steps.pick("分拣中心", "集结大厅")
    steps.pick("个人路线", "个人路线")
    c.picture("routes")
    steps.pick("聚落寻珍", "集结大厅")
    steps.pick("准备出发", "确认出击")
    steps.pick("确认出击")
    arrival(c, "depot", compass=False)
    command(back, "effect give RailFox minecraft:resistance 160 4 true")
    found = []
    previous = {"-", "550 127"}
    for i in range(2):
        target = c.until(lambda v: v not in previous and len(v.split()) == 2, "compass", 15)
        x, z = map(int, target.split())
        previous.add(target)
        steps.tp(x, z, 82)
        c.until(lambda s: "barrel" in s, f"peek {x} 81 {z}", 16)
        c.input(f"block {x} 81 {z}")
        now = opened(c)
        c.until(lambda s: "聚落原件" in s, "lore 10", 8)
        c.until(lambda s: "撤离存入" in s and "聚落原件" not in s, "lore 12", 8)
        if i == 0:
            after = settle(c, 12, "QUICK_MOVE")
            found.append(after[28][1])
            time.sleep(1)
            assert c.input("compass") == target, "spare counted as a primary"
            c.picture("primary")
        after = settle(c, 10, "QUICK_MOVE")
        assert after[29 + i] == now[10]
        found.append(now[10][1])
        close(c)
        print("SURVEY", i + 1, target, now[10], flush=True)
    c.until(lambda v: v == "550 127", "compass", 18)
    c.picture("go-home")
    steps.extract()
    c.picture("survey-return")
    steps.pick("查看仓库", "仓库")
    inventory = c.input("read")
    assert all(label in inventory for label in found), (inventory, found)
    c.picture("kept")


def test(eula):
    work, runtime, probe = prepare("survey-")
    sd, cd = stage(work, runtime, probe, eula)
    with server(sd) as back, client(cd) as c:
        run(back, c)
    assert "ERROR]" not in log(sd / "console.log")
    (row,) = check_receipts(sd, ["EXTRACTED"])
    assert row["guide"] == "SURVEY" and row["carried"] == 3, row
    assert row["credits"] == row["earned"] == row["first_bonus"] == 160, row
    print("SURVEY PASS", row["cargo_value"], "unsold", flush=True)


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--eula", required=True, type=Path)
    test(parser.parse_args().eula)
