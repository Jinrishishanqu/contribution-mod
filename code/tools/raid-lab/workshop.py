"""Real adventure packets in an isolated save. Movement fast-forwarded only by server tp.
All inventory comes from the field and UI trades, without spawning items or setting balances.
"""

import argparse
import math
import time
from pathlib import Path

from lab import client, command, log, prepare, server, stage
from landings import arrival
from search import quick


class Trial:
    def __init__(self, back, c):
        self.c = c
        self.back = back

    def pick(self, name, title=None):
        c = self.c

        def locate(items):
            return [
                row.split()[0]
                for row in items.splitlines()
                if row.split(maxsplit=2)[-1].removeprefix("◆ ") == name and int(row.split()[0]) < 54
            ]

        current = c.until(lambda t: bool(locate(t)), "read", 12)
        slot = locate(current)[-1]
        time.sleep(0.42)
        accepted = c.input(f"pick {slot} {name}")
        assert not accepted.startswith("stale "), accepted
        if title:
            c.visible(title, 18)
        time.sleep(0.32)

    def select(self, slot):
        c = self.c
        c.input(f"select {slot}")
        c.until(lambda v: len(v.split()) >= 7 and int(v.split()[6]) == slot, "status", 8)
        time.sleep(0.24)

    def tp(self, x, z, y=81):
        command(self.back, f"tp RailFox {x+.5} {y} {z+.5} 180 22")
        self.c.at(x + 0.5, y, z + 0.5, timeout=16, tolerance=0.65)

    def mode(self):
        return self.c.until(lambda s: s == "adventure", "mode", 15)

    def deploy(self):
        c = self.c
        c.input("command raid")
        c.visible("集结大厅", 20)
        self.pick("地图", "地图选择")
        self.pick("分拣中心", "集结大厅")
        self.pick("准备出发", "确认出击")
        self.pick("确认出击")
        entry = arrival(c, "depot", compass=False)
        self.mode()
        print("DEPLOY", entry, c.input("read"), flush=True)
        return entry

    def extract(self):
        self.tp(550, 127)
        c = self.c
        c.at(8.5, 81, 12.5, timeout=40)
        c.visible("已撤离", 18)
        print("EXTRACTED", c.input("status"), flush=True)

    def core(self):
        c = self.c
        for x, z in [(432, 24), (608, -56)]:
            self.tp(x, z + 2)
            c.until(lambda s: "lodestone" in s, f"peek {x} 81 {z}", 15)
            c.input(f"block {x} 81 {z}")
            c.until(lambda s: "froglight" in s, f"peek {x} 81 {z}", 15)
        self.tp(520, -22)
        c.until(lambda s: "barrel" in s, "peek 520 81 -24", 15)
        c.input("block 520 81 -24")
        assert quick(c) == "首任仓管胸牌"

    def sell(self):
        self.pick("查看仓库", "仓库")
        self.pick("首任仓管胸牌", "物资详情")
        self.pick("出售一件", "核对交易")
        self.pick("确认交易", "仓库")
        print("CREDITS", self.c.input("status"), flush=True)

    def equip(self, item):
        c = self.c
        self.pick("补给", "补给")
        for _ in range(7):
            if any(row.endswith(" " + item) for row in c.input("read").splitlines()):
                break
            self.pick("下一页")
        self.pick(item, "物资详情")
        self.pick("购买一件", "核对交易")
        self.pick("确认交易", "物资详情")
        self.pick("前往配装", "物资详情")
        self.pick("带入下局", "配装")
        assert item in c.input("read")
        print("EQUIPPED", item, flush=True)

    def aim(self, x, z, h=81):
        self.c.input(f"aim {x} {h} {z}")
        time.sleep(0.32)

    def point(self, block, h=81):
        c = self.c
        resp = c.until(lambda s: bool(s.strip()), f"near {block} {h}", 12)
        for line in resp.splitlines():
            x, z = map(int, line.split())
            for dx, dz in [(0, 1), (1, 0), (0, -1), (-1, 0)]:
                if all("air" in c.input(f"peek {x+dx} {y} {z+dz}") for y in (81, 82)):
                    self.tp(x + dx, z + dz)
                    self.aim(x, z, h)
                    print("AT", block, x, z, flush=True)
                    return x, z
        raise AssertionError(resp[:160])

    def start(self):
        c = self.c
        c.at(8.5, 81, 12.5, timeout=290)
        c.until(lambda x: x.startswith("- ") and len(x.split()) >= 6)
        self.mode()
        c.interval = 0.1
        time.sleep(5)
        c.maximize()
        time.sleep(1.5)
        command(self.back, "gamemode survival RailFox")
        time.sleep(1)
        self.mode()
        print("LOBBY", c.input("mode"), c.input("stats"), flush=True)

    def panels(self):
        c = self.c
        self.tp(520, -22)
        c.until(lambda s: "mangrove_planks" in s or bool(s.strip()), "near mangrove_planks 81", 20)
        x, z = self.point("mangrove_planks")
        pos = f"{x} 81 {z}"
        assert c.input("dig") in ("false " + pos, f"false {x} 82 {z}")
        c.input("interact")
        time.sleep(0.55)
        assert "mangrove" in c.input("peek " + pos)
        self.select(7)
        self.aim(x, z)
        c.picture("panel")
        assert c.input("dig") in ("true " + pos, f"true {x} 82 {z}")
        c.until(lambda s: "air" in s, "peek " + pos, 8)
        time.sleep(1)
        assert "air" in c.input(f"peek {x} 82 {z}")
        assert "air" in c.input("peek " + pos)
        assert "拆障短斧" in c.input("read")
        self.aim(x, z, 80)
        assert c.input("dig").startswith("false ")
        print("ADVENTURE AXE PASS", flush=True)

    def mining(self):
        c = self.c
        # Find the generated node in loaded chunks only. No assumed random placement.
        for x, z in [(520, 81), (445, 39), (583, 85), (601, -37), (440, -90)]:
            if c.input("near deepslate_copper_ore 81").strip():
                break
            self.tp(x, z, 90)
            time.sleep(0.5)
        x, z = self.point("deepslate_copper_ore")
        pos = f"{x} 81 {z}"
        self.select(7)
        assert c.input("dig") == "false " + pos
        c.input("interact")
        time.sleep(0.55)
        assert "copper_ore" in c.input("peek " + pos)
        self.select(3)
        self.aim(x, z)
        c.input("interact")
        label = c.until(lambda t: t.startswith("鉴定 · "), "overlay", 8)
        assert "探层镐" in c.input("read") and "copper_ore" in c.input("peek "+pos)
        c.picture("vein")
        assert c.input("dig") == "true " + pos
        c.until(lambda s: "barrel" in s, "peek " + pos, 10)
        time.sleep(0.55)
        assert "探层镐" not in c.input("read")
        c.input("block " + pos)
        c.visible("搜寻 · ", 14)
        time.sleep(1)
        assert any(row.startswith("12 1 ") for row in c.input("read").splitlines())
        c.picture("mineral")
        name = quick(c)
        assert name in ("琥珀萤火", "岁轮玉髓", "虹阶晶簇", "螺纹菊石")
        assert name in label
        print("ASSAY AND MINE PASS", label, name, flush=True)
        return name

    def install(self, slot, item, material, wait):
        c = self.c
        self.select(slot)
        # Exit pad and occupied sockets are illegal even with the correct tool.
        self.tp(550, 124)
        c.until(lambda s: "emerald" in s, "peek 550 80 126", 16)
        c.input("block 550 80 126")
        time.sleep(0.7)
        assert item in c.input("read") and "air" in c.input("peek 550 81 126")
        self.tp(412, 118)
        x, z = self.point("waxed_chiseled_copper", 80)
        self.tp(x, z)
        c.input(f"block {x} 80 {z}")
        time.sleep(0.65)
        assert item in c.input("read") and "air" in c.input(f"peek {x} 81 {z}")
        self.tp(x, z + 1)
        self.aim(x, z, 80)
        assert c.input("interact") == f"{x} 80 {z}"
        c.until(lambda s: material in s, f"peek {x} 81 {z}", 8)
        assert item not in c.input("read")
        if material == "tinted_glass":
            assert material in c.input(f"peek {x} 82 {z}")
        c.picture("built-" + material)
        if material == "slime_block":
            c.input("height")
            self.tp(x, z, 82)
            c.until(lambda s: float(s.split()[3]) > 84, "status", 10)
            print("SPRING PASS", c.input("height"), flush=True)
            self.tp(x + 1, z)
        if material == "shroomlight":
            command(self.back, "damage RailFox 8 minecraft:generic")
            c.until(lambda s: float(s.split()[5]) <= 16, "status", 6)
            print("HEAL", c.until(lambda s: float(s.split()[5]) > 17, "status", 18), flush=True)
        if wait:
            c.until(lambda s: "air" in s, f"peek {x} 81 {z}", wait + 15)
            assert "air" in c.input(f"peek {x} 82 {z}")
        print("PLACEMENT PASS", item, x, z, flush=True)

    def run(self):
        c = self.c
        self.start()
        base = list(map(float, c.input("stats").split()))
        self.deploy()
        command(self.back, "effect give RailFox minecraft:resistance 120 4 true")
        self.panels()
        self.core()
        self.extract()
        self.sell()
        for item in ("越岭服", "探层镐", "折光屏"):
            self.equip(item)
        c.input("close")
        self.deploy()
        command(self.back, "effect give RailFox minecraft:resistance 200 4 true")
        stats = list(map(float, c.input("stats").split()))
        assert math.isclose(stats[0] - base[0], 0.5, abs_tol=0.01) and stats[1] - base[1] == 4
        print("ATTRIBUTE PASS", base, stats, flush=True)
        self.install(4, "折光屏", "tinted_glass", 24)
        found = self.mining()
        self.extract()
        assert list(map(float, c.input("stats").split())) == base
        self.pick("查看仓库", "仓库")
        assert found in c.input("read") and "越岭服" in c.input("read")
        assert "探层镐" not in c.input("read") and "折光屏" not in c.input("read")
        c.picture("recovered")
        print("WORKSHOP PASS", found, flush=True)


def test(eula, case=Trial):
    work, runtime, probe = prepare(case.__name__.lower() + "-")
    sd, cd = stage(work, runtime, probe, eula)
    with server(sd) as back, client(cd) as c:
        case(back, c).run()
    assert "ERROR]" not in log(sd / "console.log")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--eula", required=True, type=Path)
    test(parser.parse_args().eula)
