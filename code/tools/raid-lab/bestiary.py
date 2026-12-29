"""Isolated test server. Exercise every round draw slot, vehicle, joint and animation.
Tests a repeatable flat patch above each real spawn; no change to shipping arenas or AI.
"""
import argparse
import json
import re
import time
from pathlib import Path

import casting
from counters import Fight
from encounters import SITES
from lab import ROOT, prepare, stage, client, server, verify_raid_server, check_receipts, log

SPEC = json.loads((ROOT/"code/src/main/resources/assets/contribution/raid-rigs.json").read_text("utf8"))
TABLE = dict(zip(["depot","frost","forge","grove","dune","reef","bloom","archive"],
                 [SPEC[i:i+11] for i in range(0,88,11)], strict=True))


def prepare_post(fight, key, *, warmup=1.6):
    c = fight.c
    entity = "@e[tag=contribution.raid.foe." + key + ",limit=1]"
    at = f"execute at {entity} run "
    # Stage at the enemy's own post, within its home. Clear above the map for
    # a repeatable 2.95-block range and unobstructed line of sight in every seed.
    fight.send(at+"fill ~-9 ~2 ~-9 ~9 ~2 ~9 minecraft:smooth_stone")
    fight.send(at+"fill ~-9 ~3 ~-9 ~9 ~10 ~9 minecraft:air")
    # Keep the first render and chunk mesh upload out of the short response window.
    # This platform stays inside the arena height and beyond the 17 block aggro radius.
    fight.send(at+"setblock ~ 96 ~-18 minecraft:barrier")
    fight.send(at+"tp RailFox ~ 97 ~-18 0 33")
    c.until(lambda s: abs(float(s.split()[3])-97) < .3, "status", 12)
    time.sleep(warmup)
    fight.send(at+"setblock ~ 96 ~-18 minecraft:air")
    fight.send(at+f"tp {entity} ~ ~3 ~ 180 0")
    return entity, at


def meet(fight, spec, boss, shoot, records):
    key = spec["key"]
    c = fight.c
    entity, at = prepare_post(fight, key)
    fight.send("effect give RailFox minecraft:resistance 90 4 true")
    c.input("watch-casts "+key)
    fight.send(at+"tp RailFox ~ ~ ~-3.15 0 12")
    n=len(spec["bones"])

    def target(s):
        return next((r for r in s.splitlines() if f" {key}_0" in r),"")

    rows=c.until(lambda s: f"hidden=true parts={n if boss else n+1} " in target(s), "rigs", 17)
    body=target(rows)
    assert all(f" {key}_{i}" in body for i in range(n)), body
    cast=c.until(lambda s:" · 蓄力" in s,"casts",18)
    system=c.until(lambda s: "tell_" in s and key+"_0" in s, "scene", 6)
    if shoot:
        c.input("hud off")
        time.sleep(.28)
        c.input("shot "+key+"-windup")
    # The same label can be reused on another foe. The probe also checks all
    # required bones are mounted on this root, not merely in the player's vicinity.
    c.until(lambda s:" · 破绽" in s,"casts",14)
    if shoot:
        time.sleep(.21)
        c.input("shot "+key+"-recovery")
        c.input("hud on")
    trace=c.input("casts").splitlines()
    print("MOTION",key,"joints",n," → ".join(trace),flush=True)
    entry=dict(species=key,joints=n,root=body,trace=trace,
               footprints=re.findall(r"tell_(\w+)",system))
    records.append(entry)
    fight.send("damage "+entity+" 200 minecraft:player_attack by RailFox")
    c.until(lambda s: not target(s),"rigs",7)
    c.until(lambda s: "beast_"+key+"_0" not in s,"scene",7)
    c.input("stop-casts")


def test(args):
    work,runtime,probe=prepare("bestiary-")
    sd,cd=stage(work,runtime,probe,args.eula,modded=args.modded,window="1440x900@3")
    casting.install(sd,runtime,args.draw[0])
    records=[]
    with server(sd) as back,client(cd) as c:
        fight=Fight(back,c)
        fight.start()
        for draw in args.draw:
            casting.choose(sd,draw)
            for key in args.maps:
                fight.deploy_on(key,args.modded)
                fight.send("time set 3000")
                c.interval=.055
                fight.select(6)
                table=TABLE[key]
                for target in [draw%3,3+2*draw,4+2*draw]:
                    try:
                        meet(fight, table[target], target<3,
                             args.pictures=="all" or target<3 and args.pictures=="boss", records)
                    except (TimeoutError, AssertionError):
                        report = {q: c.input(q) for q in ("cast-log","casts","rigs","scene","status")}
                        (work/"failed.json").write_text(json.dumps(report, ensure_ascii=False, indent=2), "utf8")
                        c.picture("failed")
                        raise
                    (work/"observed.json").write_text(json.dumps(records,ensure_ascii=False,indent=2),"utf8")
                fight.finish()
        if args.export:
            from lab import check_feedback
            check_feedback(sd, back, len(records)//3)
    verify_raid_server(sd)
    contacts = []
    check_receipts(sd, ["EXTRACTED"]*len(args.maps)*len(args.draw), contacts=contacts)
    assert len(contacts) * 3 == len(records)
    for i, row in enumerate(contacts):
        for j, slot in enumerate(("boss", "west", "east")):
            assert row[slot] == records[i*3+j]["species"], row
            assert row[slot+"_near"] and row[slot+"_targets"] > 0 and row[slot+"_down"], row
    unique = {r["species"] for r in records}
    if set(args.draw) == set(range(4)):
        assert unique == {spec["key"] for key in args.maps for spec in TABLE[key]}
    warnings = log(cd/"console.log").count("Received passengers")
    assert warnings == 0, warnings
    print("BESTIARY PASS", len(records), "visits", len(unique), "unique",
          "tracking warnings", warnings, flush=True)


if __name__=="__main__":
    parser=argparse.ArgumentParser()
    parser.add_argument("--eula",required=True,type=Path)
    parser.add_argument("--maps",nargs="+",choices=SITES,default=list(TABLE))
    parser.add_argument("--modded",action="store_true")
    parser.add_argument("--pictures",choices=["boss","all","none"],default="boss")
    parser.add_argument("--draw",nargs="+",type=int,choices=range(4),default=[0,1,2,3])
    parser.add_argument("--export", action="store_true")
    test(parser.parse_args())
