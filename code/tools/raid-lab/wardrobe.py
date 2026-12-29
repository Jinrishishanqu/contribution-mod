"""Inspect the real server's kit and loot on both clients. Only the disposable
lab server has the inventory catalog and outfit substitution fixture.
"""
import argparse
import json
import re
import time
from pathlib import Path

from counters import Fight
from lab import ROOT, prepare, stage, client, server, verify_raid_server, check_receipts, wait
from casting import fixture

GEAR = json.loads((ROOT / "code/src/main/resources/assets/contribution/raid-art.json").read_text("utf8"))
ARMOR = [e["key"] for e in GEAR if e.get("worn") and e["key"] != "boots"]


def request(sd, name):
    nonce = str(time.monotonic_ns())
    temp = sd/"kit.tmp"
    temp.write_text(nonce + " " + name, encoding="utf8")
    temp.replace(sd/"kit.request")

    def ack():
        try:
            response=(sd/"kit.reply").read_text("utf8")
        except (PermissionError, FileNotFoundError):
            return
        if response.startswith("ERROR"):
            raise AssertionError(response)
        if response.startswith(nonce+" "):
            return response.split(" ",1)[1]

    return wait(ack, 10, name, .08)


def validate(live):
    # Compare the component, the actual hover text and rendered name style.
    observations={}
    for line in live.strip().splitlines():
        if int(line.split()[0])>=54:
            continue
        info = re.fullmatch(r"\d+ (.+?) custom=- hover=(.+?) italic=false model=\[contribution:raid/(\w+)]",line)
        assert info and info[1]==info[2] and info[1] != "-", line
        observations[info[3]]=info[1]
    return observations


def inspect(sd, c, pictures):
    c.until(lambda s: s!="-" and len(s.split())==2, "compass", 15)
    assert c.input("gear-id FEET")=="contribution:raid/boots"
    names={}
    for i in range(3):
        expected,total=map(int,request(sd,"catalog "+str(i)).split())
        c.visible("行动物品",10)
        values=c.until(lambda s:len(s.splitlines())>=expected+6,"issued",6)
        found=validate(values)
        assert len(found)==expected, (len(found),expected,found)
        names.update(found)
        if pictures:
            c.picture("catalog-"+str(i+1))
        c.input("close")
        c.until(lambda s:s.startswith("- "),timeout=8)
    assert len(names)==total==148 and names["guide"]=="行动终端",names
    print("NAME PASS",len(names),"guide",names["guide"],"target",c.input("compass"),flush=True)
    (sd.parent/"issued.json").write_text(json.dumps(names,ensure_ascii=False,indent=2),"utf8")


def test(args):
    work, runtime, probe=prepare("wardrobe-")
    sd,cd=stage(work,runtime,probe,args.eula,modded=args.modded,window="1440x900@3")
    fixture(sd,runtime,"wardrobe","Wardrobe")
    with server(sd) as back, client(cd) as c:
        fight=Fight(back,c)
        fight.start()
        fight.deploy_on("depot",args.modded)
        fight.send("time set 3000")
        fight.send("effect give RailFox minecraft:resistance 200 4 true")
        c.interval=.065
        inspect(sd,c,not args.fast)
        # A reserved test pad eight blocks above a depot route, away from AI.
        fight.send("fill 482 95 -26 498 95 -10 minecraft:smooth_stone")
        fight.send("tp RailFox 490.5 96 -18.5 0 0")
        c.at(490.5,96,-18.5)
        fight.select(0)
        c.input("hud off")
        c.input("perspective THIRD_PERSON_FRONT")
        for key in ARMOR:
            if key!="jacket":
                request(sd,"outfit "+key)
            c.until(lambda s:s=="contribution:raid/"+key,"gear-id CHEST",6)
            if not args.fast:
                c.picture("layer-"+key)
        c.input("perspective THIRD_PERSON_BACK")
        if not args.fast:
            c.picture("layer-back")
        c.input("perspective FIRST_PERSON")
        c.input("hud on")
        c.input("look 0 -20")
        fight.select(1)
        c.input("hold-use yes")
        c.until(lambda s:int(s)>10,"draw",6)
        if not args.fast:
            c.picture("pull-bow")
        c.input("hold-use no")
        c.until(lambda s:int(s)==0,"draw",8)
        c.until(lambda s: "9 17 巡检箭" in s,"read",8)
        fight.select(8)
        c.input("look 0 0")
        if not args.fast:
            c.picture("terminal")
        fight.finish()
    verify_raid_server(sd)
    check_receipts(sd,["EXTRACTED"])
    print("WARDROBE PASS",len(ARMOR),"chests, boots, issued bow",flush=True)


if __name__=="__main__":
    parser=argparse.ArgumentParser()
    parser.add_argument("--eula",required=True,type=Path)
    parser.add_argument("--modded",action="store_true")
    parser.add_argument("--fast",action="store_true")
    test(parser.parse_args())
