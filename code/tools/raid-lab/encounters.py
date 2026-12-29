"""An isolated client visits each district, witnesses telegraphs and claims the two public trophies.

Console commands move the test character and finish guards after the telegraph. There is no
inventory injection, database write shortcut, or interaction with another Minecraft process.
"""

import casting
import argparse
import time
from pathlib import Path

from search import quick
from landings import CORE, CENTER, FREE_GATE, arrival
from lab import verify_raid_server, client, command, log, prepare, server, stage, check_receipts

# map / display / first cast / elite / total value / overview x z yaw pitch
SITES = {
    "grove": ("雨冠遗庭", "缠根", "棘叶祭司", 195, (-21, 29, -141, 20)),
    "dune": ("余晖王陵", "日蚀", "逐日侍卫", 205, (19, 33, 150, 21)),
    "reef": ("镜潮环宫", "离岸回流", "引潮歌者", 195, (-20, 32, -148, 18)),
    "bloom": ("绯灯古镇", "十字灯阵", "提灯行者", 185, (20, 33, 150, 18)),
    "archive": ("星轨书库", "星轨偏折", "巡星录事", 195, (-22, 30, -145, 17)),
    "depot": ("分拣中心", "卸货冲击", "装卸班长", 185, (-23, 33, -146, 21)),
    "frost": ("霜港冷库", "急冻", "冰舟猎手", 195, (17, 25, 135, 19)),
    "forge": ("熔芯铸造厂", "炉口喷焰", "铜甲铸工", 205, (-9, 35, -144, 18)),
}
# Player and target coordinates in the first local arena.
SECOND_ELITE = dict(depot="拨货螳",frost="雪柜獭",forge="走火铜勺",grove="翠枝螳",dune="碎陶秃鹫",
                    reef="潮晕水母",bloom="绢尾纸鸢",archive="子午天牛")
FIRST_BOSS = dict(depot="foreman",frost="admiral",forge="smith",grove="warden",dune="pharaoh",
                  reef="regent",bloom="watchman",archive="archivist")
SWITCHES = {
    "grove": (-20, -10, "jump_boost"),
    "dune": (-116, -48, None),
    "reef": (-103, 42, "speed"),
    "bloom": (-99, -67, None),
    "archive": (-63, 97, None),
}


def test(eula, keys, pack):
    work, runtime, probe = prepare("encounters-")
    sd, cd = stage(work, runtime, probe, eula, modded=not pack, window="1440x900@3")
    casting.install(sd, runtime)
    # Only this temporary instance gets extended sight for skyline verification.
    for path, old, new in (
        (sd / "server.properties", "view-distance=4", "view-distance=8"),
        (cd / "options.txt", "renderDistance:5", "renderDistance:9"),
    ):
        data = path.read_text(encoding="utf-8")
        path.write_text(data.replace(old, new), encoding="utf-8")
    with server(sd) as back, client(cd) as c:

        def press(label, following=None):
            if not pack:
                return c.press(label, following)
            default = {"地图": 7, "准备出发": 49, "确认出击": 49, "核心": 6, "关闭": 8}
            slot = default.get(label)
            if slot is None:
                listing = c.until(lambda text: label in text, "read", 12)
                slot = int(next(row for row in listing.splitlines() if label in row).split()[0])
            c.input(f"slot {slot} PICKUP")
            if following:
                c.visible(following, 16)

        def tp(x, z, yaw=180, pitch=23, y=81):
            command(back, f"tp RailFox {x + 520.5} {y} {z + 8.5} {yaw} {pitch}")
            c.at(x + 520.5, y, z + 8.5, tolerance=0.6, timeout=15)

        def use(x, z, old, new):
            pos = f"{520+x} 81 {8+z}"
            c.until(lambda s: old in s, "peek " + pos, 10)
            c.input("block " + pos)
            if old == "barrel":
                print("TOOK", quick(c), flush=True)
            c.until(lambda s: new in s, "peek " + pos, 10)

        c.at(8.5, 81, 12.5, timeout=300)
        c.until(lambda s: s.startswith("- ") and len(s.split()) >= 6)
        time.sleep(6)
        c.maximize()
        c.interval = 0.1
        command(back, "time set 3000")
        c.until(lambda s: s == "3 0", "art", 12)
        command(back, "tp RailFox 8.5 81 5.5 180 4")
        c.at(8.5, 81, 5.5)
        time.sleep(1.7)
        c.picture("staff")
        for key in keys:
            title, spell, elite, sale, camera = SITES[key]
            c.input("command raid")
            c.visible("集结大厅", 20)
            press("地图", "地图选择")
            if key == keys[0]:
                c.picture("map-choice")
            press(title, "集结大厅")
            press("准备出发", "确认出击")
            press("确认出击")
            arrival(c, key)
            assert "theme=" + key in log(sd / "console.log")
            command(
                back,
                "time set "
                + dict(bloom="12900", dune="10500", archive="13500", forge="12400").get(
                    key, "3000"
                ),
            )
            x, z, yaw, pitch = camera
            x += CENTER[key][0]
            z += CENTER[key][1]
            # One camera perch out of the route. The next build must also clear it again.
            command(back, f"setblock {520+x} 95 {8+z} minecraft:barrier")
            tp(x, z, yaw, pitch, 96)
            c.input("select 6")
            c.input("hud off")
            time.sleep(5)
            if key not in {"depot", "grove"}:
                actors = c.until(lambda s: elite in s and SECOND_ELITE[key] in s, "mobs", 12)
                assert actors.count(elite) == actors.count(SECOND_ELITE[key]) == 1, actors
            c.picture("landscape-" + key)
            if key in {"depot", "grove"}:
                # The outlying stations are now more than 170 blocks apart. Visit both.
                stations = {"depot": [(-88, 16), (88, -64)], "grove": [(-100, -60), (100, 60)]}
                for i, (x, z) in enumerate(stations[key]):
                    command(back, f"setblock {520+x} 96 {8+z+21} minecraft:barrier")
                    tp(x, z + 21, 180, 28, 97)
                    expected=elite if i==0 else SECOND_ELITE[key]
                    actors = c.until(lambda s: s.count(expected) == 1, "mobs", 16)
                    if i == 0:
                        time.sleep(2.5)
                        c.picture("station-" + key)
            c.input("hud on")
            c.input("select 0")
            if key in SWITCHES:
                x, z, effect = SWITCHES[key]
                tp(x, z + 2)
                use(x, z, "target", "froglight")
                if key == "reef":
                    tp(-114, 0)
                if effect:
                    c.until(lambda s: effect in s, "effects", 10)
                if key == "dune":
                    tp(-23, 56)
                    c.until(lambda s: "air" in s, "peek 500 81 64", 10)
                if key == "archive":
                    command(back, "setblock 488 96 8 minecraft:barrier")
                    tp(-32, 0, y=97)
                    c.until(lambda s: "lantern" in s, "peek 485 82 5", 10)
                    c.until(lambda s: "air" in s, "peek 549 82 5", 10)
                print("SWITCH", key, flush=True)
            bx, bz = CORE[key]
            command(back, "effect give RailFox minecraft:instant_health 1 4")
            command(
                back, "tp @e[tag=contribution.raid.boss,limit=1] " f"{520.5+bx} 81 {4.5+bz} 180 0"
            )
            tp(bx, bz - 7, 0, 6)
            actors = c.until(lambda s: spell + " · 蓄力" in s, "mobs", 15)
            boss_prefix="contribution:raid/beast_"+FIRST_BOSS[key]+"_"
            scene = c.until(lambda s: s.count(boss_prefix)>=4 and "tell_" in s, "scene", 8)
            assert 4<=scene.count(boss_prefix)<=7,scene
            assert all("true" in line for line in scene.splitlines() if boss_prefix in line),scene
            print("SCENE", scene[:220], flush=True)
            time.sleep(0.22)
            print("CAST", key, actors[:75], flush=True)
            c.input("shot warning-" + key)
            boss = "@e[tag=contribution.raid.boss,limit=1]"
            # First attempt interrupted by pressure. Advance phase with uncredited
            # damage, snap both actors back to a reproducible firing distance.
            command(back, f"damage {boss} 12 minecraft:magic by RailFox")
            print("INTERRUPT", key, c.until(lambda s: "施法打断" in s, "mobs", 5)[:72], flush=True)
            time.sleep(0.65)
            c.input("watch-casts")
            command(back, f"damage {boss} 21 minecraft:magic")
            time.sleep(0.5)
            command(back, "tp " + boss + f" {520.5+bx} 81 {4.5+bz} 180 0")
            tp(bx, bz - 7, 0, 6)
            command(back, "effect give RailFox minecraft:instant_health 1 4")
            attack = {"depot": "轨道冲车", "frost": "浮冰崩落"}.get(key, spell)
            print(
                "PHASE TWO",
                key,
                c.until(lambda s: attack + " · 蓄力" in s, "mobs", 14)[:90],
                flush=True,
            )
            time.sleep(0.26)
            c.input("shot surge-" + key)
            c.until(lambda s: s.startswith("- ") and 0 < float(s.split()[5]) < 20, "status", 9)
            if key in ("forge", "reef", "archive"):
                second = dict(forge="火线交锋", reef="怒涛", archive="折页")[key]
                print(
                    "COMBO", c.until(lambda s: second + " · 蓄力" in s, "casts", 6)[:88], flush=True
                )
            c.input("stop-casts")
            # Clear only managed mobs. The client must lose both passenger displays.
            command(
                back,
                "execute as @e[tag=contribution.raid.unit,type=!minecraft:text_display,"
                "type=!minecraft:item_display,x=520,y=81,z=8,distance=..278] run damage @s 1000 minecraft:player_attack by RailFox",
            )
            c.until(lambda s: "barrel" in s, f"peek {516+bx} 81 {8+bz}", 12)
            c.until(lambda s: s == "0 0", "art", 9)
            time.sleep(0.6)
            assert not c.input("mobs").strip()
            command(back, "effect give RailFox minecraft:resistance 60 4 true")
            for side in (-4, 4):
                tp(bx + side, bz + 2)
                use(bx + side, bz, "barrel", "barrel")
            c.input("command raid")
            c.visible("行动携行袋", 15)
            press("核心")
            previous = " ".join(str(v + off) for v, off in zip(FREE_GATE[key], (520, 8)))
            for step in range(5):
                target = c.until(lambda v: v != previous and v != "-", "compass", 12)
                x, z = map(int, target.split())
                h = 86 if key == "grove" and abs(x - 520) == 100 else 81
                print("LEAD", key, target, h, flush=True)
                # Stand on the objective itself. No prior knowledge of the archive page.
                tp(x - 520, z - 8, 180, 90, h + 1)
                pos = f"{x} {h} {z}"
                base = c.until(
                    lambda s: any(t in s for t in ("target", "lodestone", "barrel")),
                    "peek " + pos,
                    10,
                )
                c.input("block " + pos)
                if "barrel" in base:
                    taken = quick(c)
                    print("SEARCHED", key, taken, flush=True)
                    if (x, z) == (bx + 520, bz + 8):
                        break
                else:
                    c.until(lambda s: "froglight" in s, "peek " + pos, 10)
                previous = target
            else:
                raise AssertionError("Missing core " + key)
            c.input("command raid")
            c.visible("行动携行袋", 15)
            c.picture("packed-" + key)
            press("关闭")
            time.sleep(0.4)
            tp(*FREE_GATE[key])
            c.at(8.5, 81, 12.5, timeout=38)
            c.visible("已撤离", 15)
            c.picture("collection-" + key)
            press("关闭")
            time.sleep(0.7)
            assert not c.input("read")
            print("TROPHIES", key, sale, flush=True)
    rows = check_receipts(sd, ["EXTRACTED"] * len(keys))
    assert [e["theme"] for e in rows] == keys
    for e in rows:
        assert (
            e["kills"] >= 8
            and e["carried"] == (4 if e["theme"] == "archive" else 3)
            and e["core"]
            and e["cargo_value"] >= SITES[e["theme"]][3] + 140
        ), e
    assert sum(e["first_bonus"] for e in rows) == 160
    verify_raid_server(sd)
    print("ENCOUNTERS PASS", keys, flush=True)


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--eula", required=True, type=Path)
    parser.add_argument("--maps", nargs="+", choices=list(SITES), default=list(SITES))
    parser.add_argument(
        "--pack",
        action="store_true",
        help="Drive the vanilla chest UI with only the release pack and input probe",
    )
    options = parser.parse_args()
    test(options.eula, options.maps, options.pack)
