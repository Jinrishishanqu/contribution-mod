"""Repeatable abilities with an actual unmodified server economy and vanilla menu traffic."""

import argparse
import time
from pathlib import Path
from lab import command
from workshop import Trial, test


class PowerTrial(Trial):
    def cast(self, slot):
        c = self.c
        self.select(slot)
        c.input("use")
        c.until(lambda s: s == "true", "cooling", 6)
        print("ABILITY COOLDOWN", slot, c.input("status"), flush=True)

    def test_wayfinding(self):
        c = self.c
        self.select(3)
        c.input("height")
        old = c.input("status").split()
        c.input("look 0 -12")
        time.sleep(0.3)
        c.input("use")
        c.until(lambda s: s == "true", "cooling", 8)
        time.sleep(0.76)
        highest = float(c.input("height"))
        assert highest > 82, highest
        c.picture("leap")
        time.sleep(2.5)
        assert float(c.input("status").split()[4]) - float(old[4]) > 2
        self.cast(4)
        dest = c.until(lambda s: s != "550 127" and s != "-", "compass", 8)
        print("FIND", dest, flush=True)
        x, z = map(int, dest.split())
        self.tp(x + 1, z)
        c.until(lambda s: "deepslate_copper_ore" in s, f"peek {x} 81 {z}", 12)
        c.picture("prospect")
        print("PROSPECT PASS", flush=True)

    def spar(self, swap):
        c = self.c
        self.tp(550, 124)
        command(
            self.back,
            "tag @e[type=minecraft:husk,tag=contribution.raid.unit,tag=!contribution.raid.boss,tag=!contribution.raid.elite,limit=1] add practice",
        )
        command(self.back, "effect give @e[tag=practice] minecraft:slowness 50 10 true")
        command(self.back, "tp @e[tag=practice] 550.5 81 128.5 180 0")
        c.until(lambda s: "巡检员" in s, "mobs", 15)
        c.input("look 0 0")
        time.sleep(0.5)
        self.cast(4 if swap else 3)
        command(self.back, "damage RailFox 5 minecraft:mob_attack by @e[tag=practice,limit=1]")
        if swap:
            self.cast(3)
            c.at(550.5, 81, 128.5, timeout=8)
            c.until(lambda s: "glowing" in s, "effects", 6)
            time.sleep(0.5)
            assert float(c.input("status").split()[5]) == 20
            print("SWAP AND STILL PASS", flush=True)
        else:
            c.until(lambda s: "absorption" in s, "effects", 5)
            assert float(c.input("status").split()[5]) == 20
            print("PARRY PASS", flush=True)
        c.picture("challenge")
        command(self.back, "tp @e[tag=practice] 520.5 81 -21.5")

    def run(self):
        c = self.c
        self.start()
        items, cost = {
            "leap": (("折风羽", "听岩螺"), 400),
            "swap": (("移形花", "凝时沙漏"), 600),
            "parry": (("回响玉", "风井"), 330),
            "light": (("织影衣", "歇脚灯"), 370),
        }[case]
        for i in range(1 if cost <= 380 else 2):
            self.deploy()
            command(self.back, "effect give RailFox minecraft:resistance 180 4 true")
            self.core()
            self.extract()
            self.sell()
            if i == 0 and cost > 380:
                c.input("close")
        for n in items:
            self.equip(n)
        c.input("close")
        self.deploy()
        if case == "leap":
            self.test_wayfinding()
        elif case == "swap":
            self.spar(True)
        elif case == "parry":
            self.spar(False)
            self.install(4, "风井", "slime_block", 0)
        elif case == "light":
            stats = list(map(float, c.input("stats").split()))
            assert abs(stats[2] - 6) < 0.01 and abs(stats[3] - 0.5) < 0.01
            self.install(3, "歇脚灯", "shroomlight", 20)
        self.extract()
        self.pick("查看仓库", "仓库")
        kept = c.input("read")
        for name in items:
            assert (name in kept) == (name not in ("风井", "歇脚灯")), kept
        print("POWER PASS", case, flush=True)


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--eula", required=True, type=Path)
    parser.add_argument("--case", required=True, choices=("leap", "swap", "parry", "light"))
    args = parser.parse_args()
    case = args.case
    test(args.eula, PowerTrial)
