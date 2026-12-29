"""Observe real server counterplay and settlements on both clients.

Teleport to reproducible starts. Move with client keys inside the arenas. Only the
archery strip uses a temporary floor and a fixed target. The furnace phase uses
uncredited damage. Never grant a weapon or simulate an arrow with /damage.
"""

import casting
import argparse
import time
from pathlib import Path

from duel import BOSS
from encounters import SITES
from lab import verify_raid_server, check_receipts, client, command, log, prepare, server, stage
from landings import CORE, FREE_GATE, arrival
from parts import activate
from search import slots
from workshop import Trial


class Fight(Trial):
    def send(self, message):
        command(self.back, message)

    def deploy_on(self, key, modded):
        self.key = key
        c = self.c
        c.input("command raid")
        c.visible("集结大厅", 20)
        press = c.press if modded else self.pick
        press("地图", "地图选择")
        press(SITES[key][0], "集结大厅")
        press("准备出发", "确认出击")
        press("确认出击")
        arrival(c, key)
        self.mode()
        self.select(0)
        bx, bz = CORE[key]
        self.x, self.z = 520.5 + bx, 4.5 + bz
        c.interval = 0.04
        print("STAGE", key, self.x, self.z, flush=True)

    def finish(self):
        c = self.c
        c.input("stop-casts")
        c.input("sneak no")
        self.send("effect give RailFox minecraft:resistance 60 4 true")
        u, v = FREE_GATE[self.key]
        self.tp(520 + u, 8 + v)
        c.at(8.5, 81, 12.5, timeout=45)
        c.visible("已撤离", 18)
        c.input("close")
        c.until(lambda s: s == "3 0", "art", 12)
        time.sleep(1)

    def snap(self, dx, dz, yaw=0, y=81):
        x, z = self.x + dx, self.z + dz
        self.send(f"tp RailFox {x} {y} {z} {yaw} 12")
        self.c.at(x, y, z, tolerance=0.55, timeout=15)

    def first(self, dx, dz, spell=None, yaw=0):
        c = self.c
        self.send(f"tp {BOSS} {self.x} 81 {self.z} 180 0")
        c.input("watch-casts")
        self.snap(dx, dz, yaw)
        self.saw((spell or SITES[self.key][1]) + " · 蓄力", 14)

    def saw(self, label, wait=8):
        cast = self.c.until(lambda v: label in v, "casts", wait)
        print(self.key, "STATE", cast.replace("\n", " → "), flush=True)

    def counter(self, label, wait=8):
        self.saw(label + " · 破绽", wait)
        c = self.c
        c.until(lambda s: "tell_" not in s and "潜行压芽" not in s, "scene", 5)
        print(self.key, "RESULT", c.input("overlay"), c.input("status").split()[2:6], flush=True)
        c.input("shot counter-" + self.key)

    def walk(self, dx, dz):
        c = self.c
        x, z = self.x + dx, self.z + dz
        c.input(f"walk {x} {z}")
        c.until(lambda s: s == "stopped", "movement", 5)
        c.at(x, 81, z, tolerance=0.72, timeout=3)

    def depot(self):
        self.c.until(lambda v: "adventure" in v, "mode", 5)
        self.first(4.1, 0, "轨道冲车", 90)
        self.walk(4, -2.5)
        self.c.input("look 0 18")
        self.counter("撞停")

    def frost(self):
        self.first(0, -3.8)
        self.walk(0, -6)
        self.c.input("look 0 25")
        self.c.until(lambda v: "tell_ice" in v, "scene", 6)
        self.c.input("shot ice")
        self.counter("踏冰封冻", 11)

    def grove(self):
        self.first(0, -3)
        self.walk(0, -7)
        c = self.c
        c.input("look 0 17")
        c.until(lambda v: "潜行压芽" in v, "scene", 6)
        c.input("shot sprout")
        self.walk(0, -3)
        c.input("sneak yes")
        c.input("look 0 22")
        self.counter("根系断裂")
        c.input("sneak no")

    def bloom(self):
        self.first(-1, -3)
        self.walk(-1, -5)
        self.walk(-3, -5)
        self.c.input("look 0 8")
        self.counter("追缉中断")

    def archive(self):
        self.first(0, -3)
        self.walk(-2, -1)
        self.c.input("look -66 12")
        self.saw("折页 · 蓄力")
        self.counter("落印反噬")

    def reef(self):
        self.first(0, -3)
        c = self.c
        before = float(c.input("status").split()[5])
        c.input("sneak yes")
        self.saw("怒涛 · 蓄力")
        after = c.input("status").split()
        assert float(after[5]) >= before, after
        c.input("shot ride")
        c.input("sneak no")
        print("RIDE", before, after[2:6], flush=True)

    def forge(self):
        for x, z in ((441, 6), (593, 98)):
            activate(self, x, z)
        self.send(f"damage {BOSS} 31 minecraft:magic")
        self.first(0, -3)
        c = self.c
        print(c.input("mobs")[:150], flush=True)
        assert any(float(s.split()[-4]) <= 29 and "炉口喷焰" in s
                   for s in c.input("mobs").splitlines())
        self.walk(0, -8)
        c.input("look 0 11")
        self.saw("收招 · 破绽")
        states = c.input("casts")
        assert "火线交锋" not in states, states
        c.until(lambda v: "双泵已冷却" in v, "mobs", 6)
        c.input("shot cooled")
        print("PUMPS prevented follow-up", flush=True)

    def dune(self):
        # A full bow shot from beyond the skill range. Shoot the same line twice,
        # turn the shield around between arrows, verify HP and the stagger separately.
        c = self.c
        # The raised golden beacon at the core blocks a straight shot down x=520.
        self.x += 12
        x, z = int(self.x), int(self.z)
        self.send(f"fill {x-2} 95 {z-2} {x+2} 98 {z+13} minecraft:air")
        self.send(f"fill {x-3} 94 {z-2} {x+3} 94 {z+14} minecraft:smooth_stone")
        self.send(f"data merge entity {BOSS} {{NoAI:1b}}")
        self.send(f"tp {BOSS} {self.x} 95 {self.z} 0 0")
        self.snap(0, 11, 180, 95)
        self.select(1)
        for offset in range(1, 11):
            c.until(lambda s: "air" in s, f"peek {x} 96 {z+offset}", 8)
        c.input("watch-casts")

        def hp():
            row = c.until(lambda v: any("陵王" in s and s.split()[-2] == "95.0"
                         for s in v.splitlines()), "mobs", 10)
            return float(next(s for s in row.splitlines() if "陵王" in s).split()[-4])

        def shoot():
            c.input("look 180 2")
            time.sleep(.33)
            c.input("hold-use yes")
            c.until(lambda t: int(t) >= 23, "draw", 6)
            print("AIM", c.input("aim-check")[:245], flush=True)
            c.input("hold-use no")
            time.sleep(.32)
            print("FLIGHT", c.input("aim-check")[:245], slots(c).get(9), flush=True)

        original = hp()
        c.input("shot start-dune")
        shoot()
        time.sleep(.17)
        print("FRONT", c.input("mobs").splitlines()[0], c.input("overlay"), flush=True)
        c.until(lambda v: "正面挡箭" in v, "overlay", 5)
        assert hp() == original and slots(c)[9][0] == 17, original
        c.input("shot shield")
        self.send(f"tp {BOSS} {self.x} 95 {self.z} 180 0")
        shoot()
        self.counter("侧击破盾")
        states = c.input("mobs")
        wounded = float(next(s for s in states.splitlines() if "侧击破盾" in s).split()[-4])
        print("ARROWS", original, "→", original, "→", wounded, flush=True)
        assert wounded < original and slots(c)[9][0] == 16


def test(eula, keys, modded, measure=False):
    work, runtime, probe = prepare("counters-")
    sd, cd = stage(work, runtime, probe, eula, modded=modded, window="1440x900@3")
    casting.install(sd, runtime)
    if measure:
        import timings
        timings.install(sd, runtime)
    with server(sd) as back, client(cd) as c:
        fight = Fight(back, c)
        fight.start()
        for key in keys:
            fight.deploy_on(key, modded)
            getattr(fight, key)()
            fight.finish()
    verify_raid_server(sd)
    results = check_receipts(sd, ["EXTRACTED"] * len(keys))
    for row in results:
        assert row["counters"] == int(row["theme"] != "forge"), row
    print("COUNTERS PASS", keys, flush=True)
    if measure:
        timings.analyze(sd)


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--eula", required=True, type=Path)
    parser.add_argument("--maps", choices=list(SITES), nargs="+")
    parser.add_argument("--modded", action="store_true")
    parser.add_argument("--timings", action="store_true")
    args = parser.parse_args()
    test(args.eula, args.maps or ["dune", "bloom", "frost", "grove", "reef", "archive", "depot", "forge"], args.modded, args.timings)
