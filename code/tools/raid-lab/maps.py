"""Real-player movement, per-map machinery and reset. No edits to the server mod or database."""

import argparse
import time
from pathlib import Path

from search import quick
from landings import FREE_GATE, arrival, landing_cache
from lab import check_receipts, client, command, log, prepare, server, stage


def test(eula):
    work, runtime, probe = prepare("maps-")
    sd, cd = stage(work, runtime, probe, eula, modded=True, window="1440x900@3")
    with server(sd) as back, client(cd) as c:

        def tp(x, y, z, yaw=180, pitch=18):
            command(back, f"tp RailFox {x + 0.5} {y} {z + 0.5} {yaw} {pitch}")
            c.at(x + 0.5, y, z + 0.5, timeout=18)

        def changed(x, y, z, old, new):
            pos = f"{x} {y} {z}"
            c.until(lambda t: old in t, "peek " + pos, 12)
            c.input("block " + pos)
            if old == "barrel":
                print("TOOK", quick(c), flush=True)
            c.until(lambda t: new in t, "peek " + pos, 12)

        c.at(8.5, 81, 12.5, timeout=270)
        c.until(lambda s: s.startswith("- ") and len(s.split()) >= 6)
        time.sleep(11)
        c.maximize()
        time.sleep(3)
        c.picture("hall")
        for key, title in [("depot", "分拣中心"), ("frost", "霜港冷库"), ("forge", "熔芯铸造厂")]:
            c.input("command raid")
            c.visible("集结大厅", 18)
            c.press("地图", "地图选择")
            if key == "depot":
                c.picture("map-panel")
            c.press(title, "集结大厅")
            c.press("准备出发", "确认出击")
            c.press("确认出击")
            start = arrival(c, key)
            assert "theme=" + key in log(sd / "console.log")
            if key == "depot":
                c.input("command raid")
                c.visible("行动携行袋", 15)
                c.press("西电")
                c.until(lambda v: v == "432 24", "compass", 12)
                c.input("command raid")
                c.visible("行动携行袋", 15)
                c.press("最近出口")
                c.until(lambda v: v == "550 127", "compass", 12)
                x, z = landing_cache(start)
                target = z + (3 if z < float(start.split()[4]) else -3) + 0.5
                c.input(f"walk {x + .5} {target}")
                c.until(lambda v: v == "stopped", "movement", 20)
                print("WALK", c.at(x + 0.5, 81, target, tolerance=0.9, timeout=8), flush=True)
                c.input(f"aim {x} 81 {z}")
                time.sleep(0.65)
                assert c.input("interact") == f"{x} 81 {z}"
                print("TOOK", quick(c), flush=True)
                c.picture("trail")
            else:
                x, z = landing_cache(start)
                tp(x, 81, z + (2 if z < float(start.split()[4]) else -2))
                changed(x, 81, z, "barrel", "barrel")
            if key == "forge":
                tp(502, 81, -48)
                c.until(lambda x: "magma" in x, "peek 502 80 -50", 12)
            x, z = dict(depot=(501, -14), frost=(392, -46), forge=(441, 6))[key]
            tp(x, 81, z + 2, 180, 30)
            changed(x, 81, z, "target", "froglight")
            if key == "forge":
                tp(502, 81, -48)
                c.until(lambda x: "basalt" in x, "peek 502 80 -50", 12)
            x, z = dict(depot=(506, -30), frost=(498, -11), forge=(513, -70))[key]
            if key == "depot":
                tp(x, 86, z + 2, 180, 20)
            else:
                tp(x + 2, 86, z, 90, 20)
            changed(x, 86, z, "barrel", "barrel")
            c.picture("loft-" + key)
            x, z = FREE_GATE[key]
            tp(520 + x, 81, 8 + z, 180, 30)
            c.at(8.5, 81, 12.5, timeout=40)
            c.visible("已撤离", 18)
            c.press("关闭")
            time.sleep(0.75)
    data = log(sd / "console.log")
    assert "ERROR]" not in data
    check_maps(sd)
    print("MAPS PASS", flush=True)


def check_maps(sd):
    rows = check_receipts(sd, ["EXTRACTED"] * 3)
    assert {e["theme"] for e in rows} == {"depot", "frost", "forge"}
    assert all(e["carried"] == 2 and e["party"] == 1 for e in rows)
    assert sum(e["first_bonus"] for e in rows) == 160


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--eula", required=True, type=Path)
    test(parser.parse_args().eula)
