"""A paid loadout reached with real extracted loot. The local server console only positions and hurts the test player."""

import argparse
import time
from pathlib import Path

from search import quick
from landings import arrival
from lab import client, command, log, prepare, server, stage


def test(eula):
    work, runtime, probe = prepare("gear-")
    sd, cd = stage(work, runtime, probe, eula)
    with server(sd) as back, client(cd) as c:

        def pick(name, title=None):
            def locate(items):
                return [
                    row.split()[0]
                    for row in items.splitlines()
                    if row.split(maxsplit=2)[-1].replace("◆ ", "") == name
                    and int(row.split()[0]) < 54
                ]

            current = c.until(lambda t: bool(locate(t)), "read", 10)
            key = locate(current)[-1]
            time.sleep(0.36)
            c.input(f"slot {key} PICKUP")
            if title:
                c.visible(title, 18)
            time.sleep(0.3)

        def tp(x, y, z):
            command(back, f"tp RailFox {x + 0.5} {y} {z + 0.5} 180 22")
            c.at(x + 0.5, y, z + 0.5, timeout=12)

        def use(x, z, old, new):
            tp(x, 81, z + 2)
            name = f"{x} 81 {z}"
            c.until(lambda s: old in s, "peek " + name, 10)
            c.input("block " + name)
            c.until(lambda s: new in s, "peek " + name, 12)

        def issue(label):
            c.input("command raid")
            c.visible("集结大厅", 16)
            pick("地图", "地图选择")
            pick("分拣中心", "集结大厅")
            pick("准备出发", "确认出击")
            if label:
                assert label in c.input("read")
            pick("确认出击")
            arrival(c, "depot", compass=False)

        def equip(item, tab):
            pick("补给", "补给")
            for _ in range(tab):
                pick("下一页")
            pick(item, "物资详情")
            pick("购买一件", "核对交易")
            pick("确认交易", "物资详情")
            pick("前往配装", "物资详情")
            pick("带入下局", "配装")
            assert item in c.input("read")

        c.at(8.5, 81, 12.5, timeout=270)
        c.until(lambda x: x.startswith("- ") and len(x.split()) >= 6)
        time.sleep(1)
        issue(None)
        use(432, 24, "lodestone", "froglight")
        use(608, -56, "lodestone", "froglight")
        use(520, -24, "barrel", "barrel")
        assert quick(c) == "首任仓管胸牌"
        c.picture("core")
        tp(550, 81, 127)
        c.at(8.5, 81, 12.5, timeout=35)
        c.visible("已撤离", 18)
        pick("查看仓库", "仓库")
        pick("首任仓管胸牌", "物资详情")
        pick("出售一件", "核对交易")
        pick("确认交易", "仓库")
        print("Treasury", c.input("status"), flush=True)
        assert "380" in c.input("status")
        c.input("close")
        issue(None)
        use(432, 24, "lodestone", "froglight")
        use(608, -56, "lodestone", "froglight")
        use(520, -24, "barrel", "barrel")
        assert quick(c) == "首任仓管胸牌"
        tp(550, 81, 127)
        c.at(8.5, 81, 12.5, timeout=25)
        c.visible("已撤离", 18)
        pick("查看仓库", "仓库")
        pick("首任仓管胸牌", "物资详情")
        pick("出售一件", "核对交易")
        pick("确认交易", "仓库")
        print("Second run", c.input("status"), flush=True)
        assert "640" in c.input("status")
        equip("气动镐", 0)
        equip("信使装", 1)
        equip("急救绷带", 1)
        equip("动力活塞", 1)
        c.picture("kit")
        c.input("close")
        issue("信使装")
        inv = c.input("read")
        print(inv, flush=True)
        assert all(x in inv for x in ["信使装", "气动镐", "急救绷带", "动力活塞"])
        c.input("drop")
        time.sleep(0.4)
        assert "气动镐" in c.input("read")
        c.until(lambda s: "speed" in s, "effects", 10)
        command(back, "damage RailFox 8 minecraft:generic")
        c.until(lambda t: len(t.split()) > 6 and 0 < float(t.split()[5]) < 18)
        c.input("select 3")
        time.sleep(0.4)
        c.input("use")
        c.until(lambda t: "急救绷带" not in t and "信使装" in t, "read", 10)
        c.until(lambda t: float(t.split()[5]) >= 19)
        c.input("select 4")
        time.sleep(0.4)
        c.input("use")
        c.until(lambda t: "动力活塞" not in t and "信使装" in t, "read", 10)
        c.picture("active")
        tp(550, 81, 127)
        c.at(8.5, 81, 12.5, timeout=35)
        c.visible("已撤离", 12)
        pick("配装", "配装")
        kept = c.input("read")
        assert (
            "信使装" in kept
            and "气动镐" in kept
            and "急救绷带" not in kept
            and "动力活塞" not in kept
        )
        print("Recovered", kept, flush=True)
        c.input("close")
        issue("气动镐")
        command(back, "damage RailFox 100 minecraft:generic_kill")
        c.at(8.5, 81, 12.5, timeout=15)
        c.visible("阵亡", 12)
        pick("配装", "配装")
        lost = c.input("read")
        assert "信使装" not in lost and "气动镐" not in lost
    assert "ERROR]" not in log(sd / "console.log")
    print("GEAR PASS", flush=True)


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--eula", required=True, type=Path)
    test(parser.parse_args().eula)
