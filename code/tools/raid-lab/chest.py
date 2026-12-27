"""Exercise stock client screen slot packets, not a Java-only mock. Run after exportUiSmokePaths and jar."""

import argparse
import time
from pathlib import Path

from lab import client, command, log, prepare, server, stage


def test(eula):
    work, runtime, probe = prepare("chest-")
    sd, cd = stage(work, runtime, probe, eula)
    with server(sd) as backend, client(cd) as c:

        def pick(slot, title=None):
            c.input(f"slot {slot} PICKUP")
            if title:
                c.visible(title, 15)

        def slots_contains(words):
            return c.until(lambda x: words in x, "read", 15)

        print("SPAWN", c.at(8.5, 81, 12.5, timeout=230), flush=True)
        c.until(lambda x: x.startswith("- ") and len(x.split()) >= 6)
        assert "minecraft:air" in c.input("peek 8 -64 12")
        assert "minecraft:air" in c.input("peek 8 0 12")
        time.sleep(6)
        c.maximize()
        time.sleep(3)
        c.picture("hub")
        c.input("command raid")
        c.visible("集结大厅", 15)
        c.picture("menu")
        before = c.input("read")
        for kind in ["QUICK_MOVE", "SWAP", "THROW", "PICKUP_ALL", "CLONE"]:
            c.input(f"slot 49 {kind}")
        time.sleep(0.5)
        assert before == c.input("read")
        c.input("close")
        time.sleep(0.4)
        assert not c.input("read"), "menu item copied"
        c.input("command raid vanilla")
        c.visible("集结大厅", 15)
        pick(3, "补给")
        pick(49, "核对交易")
        slots_contains("贡献余额不足")
        pick(45, "补给")
        pick(7, "地图选择")
        c.picture("maps")
        pick(14, "集结大厅")
        slots_contains("霜港冷库")
        pick(49, "确认出击")
        c.picture("ready")
        pick(49)
        print("RUN", c.at(479.5, 81, 51.5, timeout=75), flush=True)
        assert "巡检短剑" in c.input("read")
        assert "air" in c.input("peek 479 10 51")
        assert "theme=frost" in log(sd / "console.log")
        c.picture("entry")
        command(backend, "tp RailFox 476.5 81 23.5 180 30")
        c.at(476.5, 81, 23.5)
        c.until(lambda x: "barrel" in x, "peek 476 81 21", 15)
        c.input("block 476 81 21")
        c.until(lambda x: "spruce_log" in x, "peek 476 81 21", 15)
        c.input("command raid")
        c.visible("行动携行袋", 15)
        slots_contains("10 1")
        c.picture("bag")
        c.input("close")
        command(backend, "tp RailFox 520.5 81 57.5 180 20")
        c.at(520.5, 81, 57.5)
        c.picture("evac")
        print("EVAC", c.at(8.5, 81, 12.5), flush=True)
        c.visible("已撤离", 15)
        c.picture("receipt")
        pick(49, "仓库")
        pick(49, "核对交易")
        c.picture("sell")
        pick(49, "仓库")
        slots_contains("免费巡检包")
        pick(5, "近期战报")
        slots_contains("霜港冷库")
        pick(10, "行动记录")
        pick(0, "集结大厅")
        pick(49, "确认出击")
        pick(49)
        c.at(479.5, 81, 51.5, timeout=65)
        command(backend, "tp RailFox 476.5 81 23.5 180 30")
        c.at(476.5, 81, 23.5)
        c.until(lambda x: "barrel" in x, "peek 476 81 21", 15)
        command(backend, "damage RailFox 100 minecraft:generic_kill")
        print("DEATH", c.at(8.5, 81, 12.5, timeout=18), flush=True)
        c.visible("阵亡", 15)
        c.input("close")
        time.sleep(0.5)
        assert not c.input("read")
    data = log(sd / "console.log")
    assert "Raid void dimension count=1" in data
    assert "ERROR]" not in data
    print("CHEST PASS", flush=True)


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--eula", required=True, type=Path)
    test(parser.parse_args().eula)
