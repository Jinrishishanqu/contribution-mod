"""Real 26.3 interactions with the lobby NPCs, guards and area telegraph."""

import argparse
import time
from pathlib import Path

from landings import arrival
from lab import client, command, log, prepare, server, stage


def test(eula):
    work, runtime, probe = prepare("guards-")
    sd, cd = stage(work, runtime, probe, eula, modded=True, window="1440x900@3")
    with server(sd) as back, client(cd) as c:
        print("Spawn", c.at(8.5, 81, 12.5, timeout=320), flush=True)
        c.until(lambda t: t.startswith("- ") and len(t.split()) >= 7)
        time.sleep(8)

        def tp(x, z, yaw=180, pitch=0):
            command(back, f"tp RailFox {x + 0.5} 81 {z + 0.5} {yaw} {pitch}")
            return c.at(x + 0.5, 81, z + 0.5, timeout=14, tolerance=0.25)

        c.picture("dispatch")
        print("Lobby", c.input("mobs")[:180], flush=True)
        for x, title in [(4, "仓库"), (12, "补给"), (8, "集结大厅")]:
            tp(x, 2)
            c.until(lambda text: text == "talk", "talk", 10)
            c.visible(title, 12)
            print("Service", title, flush=True)
            if title != "集结大厅":
                c.press("关闭")
                time.sleep(0.4)
        c.press("地图", "地图选择")
        c.press("霜港冷库", "集结大厅")
        c.press("准备出发", "确认出击")
        c.press("确认出击")
        arrival(c, "frost", compass=False)
        time.sleep(2)
        command(back, "tp @e[tag=contribution.raid.boss,limit=1] 479.5 81 -4.5 180 0")
        tp(479, -8, 0)
        mobs = c.until(lambda data: "急冻 · 蓄力" in data, "mobs", 10)
        print("Watch", mobs[:380], flush=True)
        assert "巡检员" in mobs and "高压哨兵" in mobs
        c.picture("frost-ring")
        tp(551, -110, 180)
        time.sleep(2.3)
        avoided = c.input("status")
        assert float(avoided.split()[5]) == 20, avoided
        print("Dodge", avoided, flush=True)
        c.visible("已撤离", 25)
        c.press("关闭")
        time.sleep(0.6)
        c.input("command raid")
        c.visible("集结大厅", 15)
        c.press("地图", "地图选择")
        c.press("霜港冷库", "集结大厅")
        c.press("准备出发", "确认出击")
        c.press("确认出击")
        arrival(c, "frost", compass=False)
        time.sleep(1.6)
        command(back, "tp @e[tag=contribution.raid.boss,limit=1] 479.5 81 -4.5 180 0")
        tp(479, -8, 0)
        print("Recharge", c.until(lambda data: "急冻 · 蓄力" in data, "mobs", 12)[:180], flush=True)
        hit = c.until(lambda data: "slowness" in data, "effects", 8)
        hp = float(c.input("status").split()[5])
        print("Hit", hp, hit[:120], flush=True)
        assert 0 < hp < 20
        c.until(lambda x: x.startswith("strike "), "strike", 5)
        time.sleep(0.5)
        print("After attack", c.input("mobs")[:155], flush=True)
        tp(551, -110, 180)
        c.at(8.5, 81, 12.5, timeout=30)
        c.visible("已撤离", 15)
        c.press("关闭")
        time.sleep(0.5)
        assert "slowness" not in c.input("effects")
        assert len(c.input("mobs").strip().splitlines()) == 3
    assert "ERROR]" not in log(sd / "console.log")
    print("GUARD PASS", flush=True)


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--eula", required=True, type=Path)
    test(parser.parse_args().eula)
