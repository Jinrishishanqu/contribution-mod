"""Exercise stock client screen slot packets, not a Java-only mock. Run after exportUiSmokePaths and jar."""

import argparse
import time
from pathlib import Path

from landings import arrival, landing_cache
from search import cycle, opened, settle, slots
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
        pick(51, "筛选分类")
        pick(14, "补给 · 防具")
        slots_contains("树眠衣")
        assert "脉冲锤" not in c.input("read")
        c.picture("armor")
        pick(7, "地图选择")
        c.picture("maps")
        pick(49, "分拣中心 · 场地简报")
        pick(52, "霜港冷库 · 场地简报")
        c.picture("field-brief")
        pick(49, "集结大厅")
        slots_contains("霜港冷库")
        pick(49, "确认出击")
        c.picture("ready")
        pick(49)
        start = arrival(c, "frost")
        print("RUN", start, flush=True)
        assert "巡检短剑" in c.input("read")
        x, z = landing_cache(start)
        c.until(lambda val: "barrel" in val, f"peek {x} 81 {z}", 15)
        assert "air" in c.input(f"peek {x} 10 {z}")
        assert "theme=frost" in log(sd / "console.log")
        c.picture("entry")
        side = 2 if z < float(start.split()[4]) else -2
        command(backend, f"tp RailFox {x+.5} 81 {z+side+.5} 180 30")
        c.at(x + 0.5, 81, z + side + 0.5)
        carried = cycle(c, x, z)
        c.input("command raid")
        c.visible("行动携行袋", 15)
        slots_contains("10 1 " + carried)
        c.picture("bag")
        pick(7, "霜港冷库 · 场地简报")
        pick(21)
        c.until(lambda v: v == "632 60", "compass", 15)
        c.input("command raid")
        c.visible("行动携行袋", 15)
        pick(2)
        c.until(lambda v: v == "460 -2", "compass", 15)
        command(backend, "tp RailFox 551.5 81 -109.5 180 20")
        c.at(551.5, 81, -109.5)
        c.picture("evac")
        time.sleep(6)
        c.at(551.5, 81, -109.5, timeout=4)
        command(backend, "tp RailFox 551.5 81 -105.5 180 20")
        c.at(551.5, 81, -105.5)
        time.sleep(0.5)
        command(backend, "tp RailFox 551.5 81 -109.5 180 20")
        c.at(551.5, 81, -109.5)
        time.sleep(10)
        c.at(551.5, 81, -109.5, timeout=4)
        print("EVAC", c.at(8.5, 81, 12.5, timeout=22), flush=True)
        c.visible("已撤离", 15)
        c.picture("receipt")
        pick(49, "仓库")
        slots_contains(carried)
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
        arrival(c, "frost", compass=False)
        command(backend, "tp RailFox 663.5 81 104.5 180 30")
        c.at(663.5, 81, 104.5)
        c.until(lambda x: "barrel" in x, "peek 663 81 102", 15)
        c.input("block 663 81 102")
        opened(c)
        settle(c, 10, "QUICK_MOVE")
        settle(c, 12)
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
