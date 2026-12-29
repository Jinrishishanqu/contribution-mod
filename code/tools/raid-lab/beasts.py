"""Verify replicated root, name components, keyframes, true melee contact and cleanup.
No contribution code is needed on the observing client. --draw uses a separate test-only mod.
"""
import argparse
import json
import time
from pathlib import Path
from counters import Fight
from duel import BOSS
from lab import verify_raid_server, ROOT, client, server, stage, prepare, log, check_receipts
from encounters import SITES
import casting


def visit(fight, key, modded, capture, strike):
    c = fight.c
    fight.deploy_on(key, modded)
    fight.send("time set 3000")
    fight.send("effect give RailFox minecraft:resistance 90 4 true")
    issued = c.until(lambda s: "巡检短剑" in s and "巡检背心" in s, "issued", 10)
    assert all(" custom=- " in slot for slot in issued.strip().splitlines()), issued
    print("ITEM_NAME", issued.strip(), flush=True)
    fight.send(f"tp {BOSS} {fight.x} 81 {fight.z} 180 0")
    fight.select(6)
    c.input("watch-casts")
    fight.snap(0, -6.4, yaw=0)
    def near(s):
        for row in s.splitlines():
            if " hidden=true parts=" not in row or "_0" not in row:
                continue
            span = float(row.split(" hidden=")[0].split()[-1].split("x")[0])
            if span > 1.6:
                return row
        return ""
    actors = c.until(near, "rigs", 15)
    primary = near(actors)
    enemy = primary.split()[-1].rsplit("_", 1)[0]
    rigs = json.loads((ROOT / "code/src/main/resources/assets/contribution/raid-rigs.json").read_text("utf8"))
    parts = len(next(e["bones"] for e in rigs if e["key"] == enemy))
    assert f"parts={parts} " in primary and all(f"{enemy}_{i}" in primary for i in range(parts)), actors
    print("RIG", key, primary, flush=True)
    fight.send(f"effect give {BOSS} minecraft:glowing 20 0 true")
    c.until(lambda s:s=="false "+str(parts),"outlines",6)
    if capture:
        c.picture(key + "-" + enemy + "-outline")
    fight.send(f"effect clear {BOSS} minecraft:glowing")
    c.until(lambda s:s=="false 0","outlines",6)
    print("GLOW PASS",parts,"joints and no carrier",flush=True)
    if capture:
        c.input("hud off")
        c.picture(key + "-" + enemy + "-front")
        c.input("hud on")
    if strike:
        fight.send(f"tp {BOSS} {fight.x} 81 {fight.z} 180 0")
        fight.snap(0, -2.68)
        fight.select(0)
        target = near(c.until(lambda s: "pick=true" in near(s), "rigs", 8))
        print("REAL CROSSHAIR", target, flush=True)
        before = float(target.split("pick=true ")[1].split()[0])
        c.until(lambda s: s.startswith("strike "), "strike", 5)
        after = near(c.until(lambda s: "pick=" in near(s) and float(near(s).split("pick=")[1].split()[1]) < before, "rigs", 6))
        delta = before - float(after.split("pick=")[1].split()[1])
        print("REAL MELEE", delta, flush=True)
        assert 0 < delta <= 8, delta
    if capture:
        c.picture(key + "-" + enemy + "-hud")
    print("OBSERVED", c.input("casts"), flush=True)
    fight.send(f"damage {BOSS} 200 minecraft:player_attack by RailFox")
    c.until(lambda s: enemy + "_0" not in s, "scene", 8)
    assert enemy + "_0" not in c.input("rigs")
    fight.finish()


def test(args):
    work, runtime, probe = prepare("beasts-")
    sd, cd = stage(work, runtime, probe, args.eula, modded=args.modded, window="1440x900@3")
    if args.draw is not None:
        casting.install(sd, runtime, args.draw[0])
    with server(sd) as back, client(cd) as c:
        fight = Fight(back, c)
        fight.start()
        for draw in args.draw or [None]:
            if draw is not None:
                casting.choose(sd, draw)
            for key in args.maps:
                visit(fight,key,args.modded,not args.skip_pictures,not args.no_contact)
    verify_raid_server(sd)
    check_receipts(sd, ["EXTRACTED"] * len(args.maps) * len(args.draw or [None]))
    print("BEASTS PASS", args.maps, args.draw, flush=True)


if __name__=="__main__":
    parser=argparse.ArgumentParser()
    parser.add_argument("--eula",required=True,type=Path)
    parser.add_argument("--maps",nargs="+",choices=SITES,default=["depot"])
    parser.add_argument("--modded",action="store_true")
    parser.add_argument("--skip-pictures",action="store_true")
    parser.add_argument("--no-contact",action="store_true")
    parser.add_argument("--draw",type=int,nargs="+")
    test(parser.parse_args())
