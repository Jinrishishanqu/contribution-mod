"""Exercise the actual eight full guides and a live draw in both interfaces.
Screenshots are the original maximized framebuffer. Test input only, no gameplay mod
on a pack-only client. Use --draw only to make a given boss reproducible for the wiki.
"""
import argparse
import json
import re
import time
from pathlib import Path

import casting
from bestiary import TABLE
from counters import Fight
from duel import BOSS
from encounters import SITES
from lab import check_receipts, client, prepare, server, stage, verify_raid_server
from landings import arrival, CORE


class Atlas(Fight):
    def init(self, modded):
        c = self.c
        self.modded = modded
        self.go = c.press if modded else self.pick
        c.at(8.5, 81, 12.5, timeout=300)
        c.until(lambda text: text.startswith("- ") and len(text.split()) >= 6)
        c.interval = .08
        time.sleep(7)
        self.size = c.maximize()
        self.send("time set 3000")
        self.send("tp RailFox 8.5 81 5.5 180 4")
        c.at(8.5, 81, 5.5)
        c.until(lambda s: s == "3 0", "art", 12)
        time.sleep(1.1)
        c.input("command raid")
        c.visible("集结大厅", 20)
        c.picture("terminal")
        self.go("补给", "补给")
        c.picture("armory")
        self.go("地图", "地图选择")
        c.picture("maps")
        self.go("场地简报", "分拣中心 · 场地简报")

    def observe(self, field, live=False):
        c = self.c
        count = 3 if live else 11
        def read(text):
            labels = [line.split("|")[0] if self.modded else line.split(maxsplit=2)[-1]
                      for line in text.splitlines()]
            return [label for label in labels if label.startswith(("首领 · ", "精英 · "))]
        seen = c.until(lambda text: len(read(text)) == count,
                       "buttons" if self.modded else "read", 14)
        names = read(seen)
        assert len(set(names)) == count and sum(n.startswith("首领") for n in names) == (1 if live else 3), names
        if not self.modded:
            issued = c.input("issued")
            for label in names:
                stack = next(s for s in issued.splitlines() if " hover="+label+" italic=" in s)
                assert " custom=- " in stack and " italic=false " in stack, stack
            faces = re.findall(r"contribution:raid/face_(\w+)", issued)
            assert len(faces) == count and len(set(faces)) == count, faces
            if not live:
                assert set(faces) == {p["key"] for p in TABLE[field]}, faces
        print("GUIDE", field, names, flush=True)
        return names

    def all_maps(self):
        c = self.c
        seen = {}
        for i, field in enumerate(TABLE):
            title = SITES[field][0]
            if i:
                self.go("下一页", title+" · 场地简报")
            self.go("敌人图鉴", "敌人图鉴 · "+title)
            seen[field] = self.observe(field)
            c.input("clear-hover")
            c.picture("guide-"+field)
            if field in {"depot","archive"}:
                self.go(seen[field][0], seen[field][0].split(" · ", 1)[1])
                c.picture("profile-"+field)
                self.go("上一位", seen[field][-1].split(" · ", 1)[1])
                self.go("下一位", seen[field][0].split(" · ", 1)[1])
                self.go("返回", "敌人图鉴 · "+title)
                assert self.observe(field) == seen[field]
            self.go("返回", title+" · 场地简报")
        self.go("下一页", "分拣中心 · 场地简报")
        return seen

    def mission(self, field, seen):
        c = self.c
        self.key = field
        for key in list(TABLE)[1:list(TABLE).index(field)+1]:
            self.go("下一页", SITES[key][0]+" · 场地简报")
        self.go("选这张图", "集结大厅")
        self.go("准备出发", "确认出击")
        c.picture("departure")
        self.go("确认出击")
        arrival(c, field)
        self.mode()
        self.send("time set 3000")
        self.send("effect give RailFox minecraft:resistance 120 4 true")
        self.select(8)
        c.input("use")
        c.visible("行动携行袋", 18)
        self.go("简报", SITES[field][0]+" · 场地简报")
        self.go("本局敌人","本局敌人")
        live = self.observe(field, True)
        assert all(foe in seen[field] for foe in live)
        time.sleep(4.8)
        c.input("clear-hover")
        c.picture("this-run")
        if field in {"forge", "depot"}:
            self.go(live[1])
            c.until(lambda t: t.startswith("- ") and len(t.split()) >= 6, timeout=10)
            target = {"forge":"488 -60","depot":"432 24"}[field]
            c.until(lambda s: s == target, "compass", 12)
            names = c.input("issued")
            assert "行动终端 custom=- hover=行动终端 italic=false " in names, names
            print("WEST POWER", target, "via", live[1], flush=True)
            # Record the normal held-name banner after retargeting the lodestone.
            self.select(0)
            c.picture("named-knife")
            self.select(8)
            c.picture("named-terminal")
            assert c.input("compass") == target
            c.input("command raid")
            c.visible("行动携行袋", 12)
        else:
            self.go("返回", SITES[field][0]+" · 场地简报")
            self.go("携行袋", "行动携行袋")
        c.picture("inventory")
        c.input("close")
        self.select(0)
        c.input("watch-casts")
        self.x, self.z = 520.5+CORE[field][0], 4.5+CORE[field][1]
        self.send(f"tp {BOSS} {self.x} 81 {self.z} 180 0")
        self.snap(0, -3.7, 0)
        c.input("look 0 11")
        c.until(lambda s:" · 蓄力" in s, "casts", 12)
        c.until(lambda s:"tell_" in s and "beast_" in s, "scene", 6)
        time.sleep(.70)
        c.input("shot warning")
        c.input("hud off")
        time.sleep(.36)
        c.input("shot posture")
        c.input("hud on")
        self.send("damage "+BOSS+" 200 minecraft:player_attack by RailFox")
        c.until(lambda s:"_0" not in s,"rigs",10)
        self.finish()
        return live


def test(args):
    work,runtime,probe = prepare("guide-")
    sd,cd = stage(work,runtime,probe,args.eula,modded=args.modded,window="1440x900@3")
    if args.draw is not None:
        casting.install(sd,runtime,args.draw)
    with server(sd) as back, client(cd) as c:
        guide = Atlas(back,c)
        guide.init(args.modded)
        seen = guide.all_maps()
        live = guide.mission(args.map,seen)
        evidence = dict(modded=args.modded, window=guide.size, map=args.map, all=seen, live=live)
        (work/"guides.json").write_text(json.dumps(evidence,ensure_ascii=False,indent=2),"utf8")
    verify_raid_server(sd)
    check_receipts(sd, ["EXTRACTED"])
    print("GUIDES PASS", len(seen), live, flush=True)


if __name__=="__main__":
    parser=argparse.ArgumentParser()
    parser.add_argument("--eula", required=True, type=Path)
    parser.add_argument("--modded", action="store_true")
    parser.add_argument("--map", choices=TABLE, default="forge")
    parser.add_argument("--draw", type=int, choices=range(4))
    test(parser.parse_args())
