"""Real field uses. Move between areas with tp, never inject, replace or cash out inventory."""
import argparse
import time
from pathlib import Path

from encounters import SITES
from lab import check_receipts, client, command, log, prepare, server, stage
from landings import FREE_GATE, arrival, landing_cache
from search import quick, slots
from workshop import Trial

KITS = {
    "forge": ("压力计", "液压开矿"),
    "archive": ("偏光玻璃", "货单扫描"),
    "dune": ("镀锌螺栓", "改装箭头"),
    "grove": ("断裂线缆", "绊索"),
    "frost": ("旧站台票", "撤离存根"),
    "depot": ("玻璃保险丝", "旁路接线"),
    "bloom": ("传动皮带", "绊索"),
    "reef": ("防水密封圈", "液压开矿"),
}


def activate(trial, x, z):
    c = trial.c
    trial.tp(x, z+2)
    c.until(lambda s: "target" in s or "lodestone" in s, f"peek {x} 81 {z}", 12)
    c.input(f"block {x} 81 {z}")
    c.until(lambda s: "froglight" in s, f"peek {x} 81 {z}", 12)


def fold(trial):
    c = trial.c
    old_interval = c.interval
    c.interval = .06
    problems = []
    try:
        for centre in (-91, -29, 30):
            trial.tp(520 + centre, 8 - 75, 86)
            pad = c.until(lambda s: s.strip(), "near purpur_block 80", 14)
            candidates = [tuple(map(int, row.split())) for row in pad.splitlines()]
            x, z = min(candidates, key=lambda pair: abs(pair[0] - (520 + centre)))
            trial.tp(x, z)
            c.until(lambda s: "purpur_block" in s, f"peek {x} 80 {z}", 8)
            c.input("sneak yes")
            time.sleep(.22)
            c.input(f"block {x} 80 {z}")
            time.sleep(.55)
            data = c.input("status").split()
            message = c.input("overlay")
            c.input("sneak no")
            if len(data) > 5 and float(data[4]) > 80:
                # Both galleries receive the same seed offsets and the pairing rotates laterally.
                assert abs(float(data[4]) - (z + 161.5)) < 1.5, data
                c.picture("fold")
                print("FOLD PASS", x, z, "->", data[2:5], message, flush=True)
                return
            problems.append((x, z, data[2:5], message))
    finally:
        c.interval = old_interval
        c.input("sneak no")
    raise AssertionError(("No reachable free fold", problems))


def test(eula, keys, modded):
    work, runtime, probe = prepare("parts-")
    sd, cd = stage(work,runtime,probe,eula,modded=modded,window="1440x900@3")
    expected = {}
    with server(sd) as back, client(cd) as c:
        trial = Trial(back,c)
        press = c.press if modded else trial.pick
        trial.start()
        for key in keys:
            label, recipe = KITS[key]
            c.input("command raid")
            c.visible("集结大厅", 20)
            press("地图","地图选择")
            press(SITES[key][0],"集结大厅")
            press("准备出发","确认出击")
            press("确认出击")
            start=arrival(c,key)
            command(back,"effect give RailFox minecraft:resistance 180 4 true")
            x,z=landing_cache(start,True)
            trial.tp(x,z,82)
            c.until(lambda s:"barrel" in s,f"peek {x} 81 {z}",15)
            c.input(f"block {x} 81 {z}")
            assert quick(c)==label
            print(key, "TRANSPORT",label,flush=True)

            def spend(fail=False):
                c.input("command raid")
                c.visible("行动携行袋",15)
                press(label,"现场改装")
                if fail or key in ("archive","frost"):
                    c.picture("use-"+key)
                press("消耗 1 件 · "+recipe)
                c.until(lambda s:s.startswith("- "),"status",12)
                time.sleep(.6)
                inv=slots(c)
                assert ((1,label) in inv.values())==fail,inv
                print(c.input("overlay"),flush=True)
                print(key,"KEPT" if fail else "SPENT",label,flush=True)

            carried=0
            if recipe=="液压开矿":
                # No vein is inside a reserved deployment pad.
                trial.tp(x,z,82)
                spend(True)
                if not c.input("near deepslate_copper_ore 81").strip():
                    trial.tp(478,123,87)
                u,v=trial.point("deepslate_copper_ore")
                spend()
                c.until(lambda s:"barrel" in s,f"peek {u} 81 {v}",10)
                c.until(lambda s:"glowing" in s,"effects",8)
                c.input(f"block {u} 81 {v}")
                c.visible("搜寻 · ",12)
                time.sleep(.88)
                assert 12 not in slots(c)
                assert quick(c) in ("琥珀萤火","岁轮玉髓","虹阶晶簇","螺纹菊石")
                carried+=1
            else:
                old=c.input("compass")
                spend()
                if key=="archive":
                    c.until(lambda t:t not in (old,"-"),"compass",10)
                    fold(trial)
                elif key=="dune":
                    assert slots(c)[9]==(24,"巡检箭")
                    trial.tp(445,25,87)
                    response=c.until(lambda t:t.strip(),"near gold_block 81",14)
                    u,v=map(int,response.splitlines()[0].split())
                    assert u<520
                    activate(trial,404,-40)
                    trial.tp(u,v,86)
                    c.until(lambda s:"air" in s,f"peek {u} 81 {v}",15)
                    print("SEAL PASS",u,v,flush=True)
                elif key=="depot":
                    activate(trial,432,24)
                elif key in ("grove","bloom"):
                    # Only move an existing ordinary guard to the wire. Inspect the actual
                    # server-side AI flag and verify the trap also releases the guard.
                    command(back, f"tp @e[type=minecraft:husk,tag=!contribution.raid.boss,tag=!contribution.raid.elite,limit=1] {x+.5} 82 {z+.5}")
                    time.sleep(.65)
                    command(back,'execute as @e[type=minecraft:husk,tag=!contribution.raid.boss,tag=!contribution.raid.elite,nbt={NoAI:1b}] run say WIRE_OK_'+key)
                    c.until(lambda _: "WIRE_OK_"+key in log(sd/"console.log"),"status",8)
                    time.sleep(5)
                    command(back,'execute as @e[type=minecraft:husk,tag=!contribution.raid.boss,tag=!contribution.raid.elite,nbt={NoAI:1b}] run say STUCK_'+key)
                    trial.tp(440 if key=="grove" else 460, -88 if key=="grove" else -73,90)
                    response=c.until(lambda t:t.strip(),"near barrel 86",12)
                    u,v=map(int,response.splitlines()[0].split())
                    trial.tp(u,v,87)
                    c.input(f"block {u} 86 {v}")
                    c.visible("上层藏匣",12)
                    quick(c)
                    carried+=1
                    assert "STUCK_"+key not in log(sd/"console.log")
                    print("WIRE + GALLERY PASS",key,flush=True)
            u,v=FREE_GATE[key]
            trial.tp(520+u,8+v)
            if key=="frost":
                time.sleep(6)
                print("GATE",c.input("overlay"),flush=True)
                trial.tp(520+u,8+v-4)
                time.sleep(.75)
                print("OUT",c.input("overlay"),flush=True)
                trial.tp(520+u,8+v)
                after=time.monotonic()
                time.sleep(.65)
                print("BACK",c.input("overlay"),flush=True)
            c.at(8.5,81,12.5,timeout=45)
            c.visible("已撤离",18)
            if key=="frost":
                resumed=time.monotonic()-after
                assert resumed<14,resumed
                print("STUB PASS",round(resumed,2),"seconds after stepping back",flush=True)
            expected[key]=carried
            c.input("close")
            time.sleep(1)
    assert "ERROR]" not in log(sd/"console.log")
    rows=check_receipts(sd,["EXTRACTED"]*len(keys))
    assert all(r["carried"]==expected[r["theme"]] for r in rows),rows
    for r in rows:
        assert r["parts"] == 1 and r["parts_value"] > 0, r
        assert (r["folds"] == 1) == (r["theme"]=="archive"), r
        assert (r["resumes"] > 0) == (r["theme"]=="frost"), r
        assert r["surveyed"]==int(r["theme"] in ("grove","bloom")), r
    print("PARTS PASS",expected,flush=True)


if __name__=="__main__":
    parser=argparse.ArgumentParser()
    parser.add_argument("--eula",required=True,type=Path)
    parser.add_argument("--maps",choices=list(KITS),nargs="+")
    parser.add_argument("--modded",action="store_true")
    args=parser.parse_args()
    test(args.eula,args.maps or list(KITS),args.modded)
