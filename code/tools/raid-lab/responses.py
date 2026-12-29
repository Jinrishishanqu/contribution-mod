"""16 paired map-specific encounters. Real vanilla movement keys, yaw and sneak from
the observing client, with a temporary pad on the selected boss's own home. Only the
test world uses casting.install and console positioning. No immunity during the challenge.
"""
import argparse
import json
import time
import traceback
from pathlib import Path

from bestiary import TABLE, prepare_post
from counters import Fight
from duel import BOSS
from lab import prepare, stage, client, server, verify_raid_server, check_receipts
import casting

CASES = {
    # enemy -> (initial tell, probe the second phase, expected opening after the inputs)
    "pollen": ("眠粉", False, "屏息"),
    "angler": ("幽光饵", False, "断线"),
    "taiko": ("低鼓", True, "鼓面崩裂"),
    "gantry": ("落钩", True, "吊索脱扣"),
    "dynamo": ("磁通", False, "磁极短接"),
    "bellows": ("吸风", False, "风箱泄压"),
    "astrolabe": ("星尺", False, "收招"),
    "vixen": ("狐灯", False, "纸影散去"),
    "snap": ("闭萼", False, "落印反噬"),
    "palimpsest": ("浸墨", False, "落印反噬"),
    "aurora": ("切冰", False, "滑行急停"),
    "iceclaw": ("合钳", True, "收招"),
    "stinger": ("尾钉", False, "尾针扎地"),
    "solstice": ("金轮", False, "撞停"),
    "turtle": ("城垒", False, "城壳开裂"),
    "crucible": ("泼釉", True, "收招"),
}


def trial_origin(fields, player):
    # The player has been teleported onto the test pad. The mob's Y in the
    # first client frame may still be interpolating up from the original map.
    # Use the pad height at the player's feet; keep both horizontal checks.
    x, _, z = map(float, fields.split()[:3])
    px, y, pz = map(float, player.split()[2:5])
    if abs(px - x) > .5 or abs(pz - (z - 3.15)) > .5:
        raise AssertionError("Player and boss are not at the same test post")
    return x, y, z


class Reactions(Fight):
    def prepare(self, enemy):
        c = self.c
        self.enemy=enemy
        first,angry,_=CASES[enemy]
        self.send("time set 3000")
        _, at = prepare_post(self, enemy, warmup=5.0)
        if enemy=="solstice":
            self.send(at+"fill ~-2 ~ ~-5 ~2 ~3 ~-5 minecraft:stone_bricks")
        if angry:
            self.send(f"damage {BOSS} 35 minecraft:magic")
        c.interval=.025
        c.input("watch-casts "+enemy)
        self.send(at+"tp RailFox ~ ~ ~-3.15 0 12")
        self.saw(first+" · 蓄力",15)
        body=c.until(lambda s:f" {enemy}_0" in s,"rigs",4)
        fields=next(l.split(" @ ")[1] for l in body.splitlines() if f" {enemy}_0" in l)
        start = c.input("status")
        self.x, self.y, self.z = trial_origin(fields, start)
        self.before=float(fields.split("pick=")[1].split()[1])
        self.hp = float(start.split()[5])
        if angry:
            assert self.before<31,self.before
        self.origin=(self.x,self.y,self.z)

    def walk(self, x, z):
        c=self.c
        x+=self.x
        z+=self.z
        c.input(f"walk {x} {z}")
        c.until(lambda s:s=="stopped","movement",4)
        return c.at(x,self.y,z,tolerance=.74,timeout=2)

    def react(self):
        c=self.c
        key=self.enemy
        if key=="pollen":
            c.until(lambda v:"站稳别动" in v,"overlay",4)
        elif key=="angler":
            c.until(lambda v:"现在背对它" in v,"overlay",4)
            c.input("look 180 0")
        elif key=="taiko":
            c.until(lambda v:"现在起跳" in v,"overlay",5)
            c.input("jump yes")
            time.sleep(.26)
            c.input("jump no")
            self.saw("花鼓阵 · 蓄力")
            c.until(lambda v:"落地潜行" in v,"overlay",4)
            c.input("sneak yes")
        elif key=="dynamo":
            c.input("sneak yes")
            self.saw("极性反转 · 蓄力")
            c.input("sneak no")
            self.walk(0,-1.6)
        elif key=="gantry":
            self.walk(3.45,-5.3)
            self.saw("砧压 · 蓄力")
        elif key=="bellows":
            self.walk(2.9,-1.6)
            self.saw("熔风 · 蓄力")
            self.walk(1.8,1.8)
        elif key=="astrolabe":
            self.walk(2,-3.15)
            self.saw("转轴 · 蓄力")
            self.walk(2,-2.45)
        elif key=="vixen":
            self.walk(3,-3.15)
            self.saw("返影 · 蓄力")
        elif key=="snap":
            self.walk(0,-1.56)
            self.saw("吞露 · 蓄力")
            self.walk(0,-6.2)
        elif key=="palimpsest":
            self.walk(1.82,-1.68)
            self.saw("誊写 · 蓄力")
            self.walk(-3.8,-1.68)
        elif key=="aurora":
            self.walk(3.1,-3.15)
        elif key=="iceclaw":
            self.walk(0,-5.9)
            self.saw("冰鳌 · 蓄力")
            self.walk(2,-5.9)
        elif key=="stinger":
            self.walk(3.15,-5.8)
        elif key=="solstice":
            self.walk(2.8,-3.15)
        elif key=="turtle":
            self.walk(0,-1.51)
            self.saw("崩潮 · 蓄力")
            self.walk(2,-1.55)
        elif key=="crucible":
            self.walk(3.8,-1.6)
            self.saw("窑变 · 蓄力")
            c.until(lambda s:"绕开旧火池" in s, "overlay",2)
            c.input("shot crucible-overlap")
            # Keep moving past the current marker. Doubling back traverses the old pool.
            self.walk(-1.6,-3.95) if self.backtrack else self.walk(5.55,2.15)
        else:
            raise AssertionError(key)

    def verify(self):
        c=self.c
        goal=CASES[self.enemy][2]
        self.saw(goal+" · 破绽",8)
        status=c.input("status").split()
        hp=float(status[5])
        if goal=="落印反噬":
            line=next(line for line in c.input("rigs").splitlines() if f" {self.enemy}_0" in line)
            end=float(line.split("pick=")[1].split()[1])
            assert abs(self.before-5-end)<.01,(self.before,end)
        print("RESPONSE",self.enemy,"hp",self.hp,hp,"at",status[2:5],c.input("overlay"),flush=True)
        if self.backtrack:
            assert hp<self.hp,("Standing on old embers should hurt",self.hp,hp)
        else:
            assert hp>=self.hp,(self.hp,hp)
        c.input("shot "+self.enemy+"-counter")
        return dict(species=self.enemy,cast=c.input("casts").splitlines(),hp=hp,
                    before=self.hp,origin=self.origin,label=c.input("overlay"))


def run_cases(sd, back, c, cases, modded, cross_pool=False):
    """Use an existing connection, including a client that has just changed backends."""
    work = sd.parent
    data = []
    fight=Reactions(back,c)
    fight.start()
    for key in cases:
        theme,idx=next((name,i) for name,foes in TABLE.items()
                       for i,spec in enumerate(foes[:3]) if spec["key"]==key)
        casting.choose(sd,idx)
        fight.deploy_on(theme,modded)
        fight.backtrack=cross_pool and key=="crucible"
        try:
            fight.prepare(key)
            fight.react()
            data.append(fight.verify())
        except (TimeoutError,AssertionError,StopIteration) as ex:
            failure=dict(species=key,trace=c.input("casts"),status=c.input("status"),
                         overlay=c.input("overlay"),body=c.input("rigs"),error=str(ex))
            traceback.print_exc()
            print("COUNTER FAILURE",failure,flush=True)
            c.input("shot "+key+"-failed")
            data.append(failure)
        (work/"responses.json").write_text(json.dumps(data,ensure_ascii=False,indent=2),"utf8")
        c.input("jump no")
        c.input("sneak no")
        fight.send("effect give RailFox minecraft:resistance 30 4 true")
        fight.send("damage "+BOSS+" 200 minecraft:player_attack by RailFox")
        fight.finish()
    return data


def verify_cases(work, data, results, encounters):
    assert len(data) == len(results) == len(encounters)
    for slot,observation,contact in zip(data,results,encounters,strict=True):
        assert contact["boss"] == slot["species"] and contact["boss_down"],contact
        assert contact["boss_near"] and contact["boss_targets"] > 0,contact
        assert contact["boss_counters"] == observation["counters"],contact
        slot["targets"] = contact["boss_targets"]
        slot["exposed"] = contact["boss_exposed"]
        assert observation["theme"]==next(k for k,foes in TABLE.items() if slot["species"] in [f["key"] for f in foes])
        slot["counters"]=observation["counters"]
    (work/"responses.json").write_text(json.dumps(data,ensure_ascii=False,indent=2),"utf8")
    failed = [row["species"] for row in data if "error" in row]
    assert not failed,failed
    print("RESPONSES PASS",len(data),sum(r["counters"] for r in results),"credited inputs",flush=True)


def test(args):
    work,runtime,probe=prepare("responses-")
    sd,cd=stage(work,runtime,probe,args.eula,modded=args.modded,window="1440x900@3")
    casting.install(sd,runtime)
    with server(sd) as back, client(cd) as c:
        data = run_cases(sd, back, c, args.cases, args.modded, args.cross_pool)
        if args.export:
            from lab import check_feedback
            check_feedback(sd, back, len(data))
    verify_raid_server(sd)
    encounters=[]
    results=check_receipts(sd,["EXTRACTED"]*len(data),contacts=encounters)
    verify_cases(work, data, results, encounters)


if __name__=="__main__":
    parser=argparse.ArgumentParser()
    parser.add_argument("--eula",required=True,type=Path)
    parser.add_argument("--cases",nargs="+",choices=CASES,default=list(CASES))
    parser.add_argument("--modded",action="store_true")
    parser.add_argument("--cross-pool",action="store_true")
    parser.add_argument("--export", action="store_true")
    test(parser.parse_args())
