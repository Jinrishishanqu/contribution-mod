"""Real-player movement, per-map machinery and reset. No edits to the server mod or database."""

import argparse
import time
from pathlib import Path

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
            c.at(479.5, 81, 51.5, timeout=95)
            assert "theme=" + key in log(sd / "console.log")
            c.until(lambda v: v == "520 57", "compass", 12)
            if key == "depot":
                c.input("command raid")
                c.visible("行动携行袋", 15)
                c.press("西电")
                c.until(lambda v: v == "487 8", "compass", 12)
                c.input("command raid")
                c.visible("行动携行袋", 15)
                c.press("最近出口")
                c.until(lambda v: v == "520 57", "compass", 12)
                c.input("walkNorth 21.75")
                print("WALK", c.at(479.5, 81, 21.5, timeout=35), flush=True)
                c.input("look 90 22")
                changed(476, 81, 21, "barrel", "spruce_log")
                c.picture("trail")
            else:
                tp(479, 81, 21, 90)
                changed(476, 81, 21, "barrel", "spruce_log")
            if key == "forge":
                c.until(lambda x: "magma" in x, "peek 502 80 14", 12)
            tp(501, 81, 20, 180, 30)
            changed(501, 81, 18, "target", "froglight")
            if key == "forge":
                c.until(lambda x: "basalt" in x, "peek 502 80 14", 12)
            tp(506, 86, 4, 180, 20)
            changed(506, 86, 2, "barrel", "spruce_log")
            c.picture("loft-" + key)
            tp(506, 86, 19, 180, 15)
            c.picture(key)
            tp(520, 81, 57, 180, 30)
            c.at(8.5, 81, 12.5, timeout=25)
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
    assert sum(e["first_bonus"] for e in rows) == 120


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--eula", required=True, type=Path)
    test(parser.parse_args().eula)
