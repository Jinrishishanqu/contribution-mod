"""Mixed-client field tests. Pay for armor via normal core runs, compare co-op to contested."""
import argparse
from pathlib import Path
import time

from lab import command, check_receipts, log
from party import tandem
from rivals import deploy
from workshop import Trial


def hp(c):
    return float(c.input("status").split()[5])


class Member(Trial):
    def send(self,text):
        command(self.back,text)

    def tp(self,x,z,y=81):
        self.send(f"tp DockCat {x+.5} {y} {z+.5} 180 0")
        self.c.at(x+.5,y,z+.5,timeout=16,tolerance=.65)

    def solo(self,item):
        while True:
            self.deploy()
            # Avoid a guard closing the funding run's core screen before the second client clicks.
            self.send("effect give DockCat minecraft:resistance 120 4 true")
            self.send("attribute DockCat minecraft:knockback_resistance base set 1")
            self.core()
            self.send("attribute DockCat minecraft:knockback_resistance base set 0")
            self.tp(550,127)
            self.c.visible("已撤离",36)
            self.sell()
            credits=int(self.c.input("status").split()[-1])
            self.sales+=1
            if credits>=(420 if item=="重装甲" else 305):
                break
            self.c.input("close")
        self.equip(item)
        self.c.input("close")

    def lane(self,host):
        self.send("fill 516 94 27 524 94 39 minecraft:smooth_stone")
        self.send("tp RailFox 520.5 95 37.5")
        host.at(520.5,95,37.5)
        self.tp(520,35,95)
        # The preceding raid deliberately ends on slot 9. Check the server reset was received.
        self.c.until(lambda r:len(r.split())>=7 and r.split()[6]=="0", "status", 6)
        self.select(8)
        self.c.input("sneak yes")
        time.sleep(1.5)

    def use(self,text):
        self.c.input("use")
        print("ACT",self.c.until(lambda s:text in s,"overlay",5),flush=True)

    def medic(self,host,pvp):
        self.send("damage RailFox 10 minecraft:generic")
        host.until(lambda s:float(s.split()[5])<17,timeout=5)
        start=(hp(host),hp(self.c))
        if not pvp:
            self.send("fill 518 95 36 522 97 36 minecraft:stone")
            self.c.until(lambda v:"stone" in v,"peek 520 96 36",6)
            self.use("受伤合作队友")
            assert start==(hp(host),hp(self.c))
            self.send("fill 518 95 36 522 97 36 minecraft:air")
            self.c.until(lambda v:"air" in v,"peek 520 96 36",6)
            time.sleep(.4)
        self.use("受伤合作队友" if pvp else "分给")
        time.sleep(.5)
        after=(hp(host),hp(self.c))
        print("MEDIC",pvp,start,after,flush=True)
        if pvp:
            assert after==start
        else:
            assert abs(after[0]-start[0]-4)<.01 and after[1]==start[1]-4
            self.use("还需")
            assert after==(hp(host),hp(self.c))

    def shield(self,host,pvp):
        self.send("tag @e[type=minecraft:husk,tag=!contribution.raid.boss,tag=!contribution.raid.elite,limit=1] add post")
        self.send("data merge entity @e[tag=post,limit=1] {NoAI:1b}")
        self.send("tp @e[tag=post] 520.5 95 32.5")
        self.c.until(lambda s:"520.5 95.0 32.5" in s,"mobs",8)
        start=(hp(host),hp(self.c))

        def attack():
            for player in ("RailFox","DockCat"):
                self.send("damage "+player+" 7 minecraft:mob_attack by @e[tag=post,limit=1]")
            time.sleep(.45)
            return hp(host),hp(self.c)

        self.use("架盾")
        after=attack()
        print("SHIELD",pvp,start,after,flush=True)
        assert after[1]==start[1] and (after[0]<start[0])==pvp
        if not pvp:
            self.send("tp @e[tag=post] 524.5 95 35.5")
            self.c.until(lambda s:"524.5 95.0 35.5" in s,"mobs",5)
            flank=attack()
            assert flank[0]<start[0] and flank[1]<start[1],flank
            print("FLANK",flank,flush=True)

    def finish(self,host):
        self.c.input("sneak no")
        self.send("tp DockCat 550.1 81 127.5")
        self.send("tp RailFox 550.9 81 127.5")
        self.send("fill 516 94 27 524 94 39 minecraft:air")
        for client in [host,self.c]:
            client.visible("已撤离",42)
            client.input("close")
        time.sleep(1)


def test(eula,labels):
    with tandem(eula,"formation-") as (sd,_,_,back,host,guest):
        trial=Member(back,guest)
        trial.sales=0
        trial.send("gamerule minecraft:natural_health_regeneration false")
        trades=[]
        for name in labels:
            medic=name=="medic"
            trial.solo("灯医褂" if medic else "重装甲")
            trades.append(("BUY",-305 if medic else -420))
            for pvp in (False,True):
                deploy(host,guest,"depot",pvp)
                trial.lane(host)
                if medic:
                    trial.medic(host,pvp)
                else:
                    trial.shield(host,pvp)
                trial.finish(host)
    rows=check_receipts(sd,["EXTRACTED"]*(trial.sales+len(labels)*4),trades+[("SELL",140)]*trial.sales)
    assert sum(e["contested"] for e in rows)==len(labels)*2
    assert sum(e["maneuvers"] for e in rows)==sum(1 if k=="medic" else 2 for k in labels)
    assert "ERROR]" not in log(sd/"console.log")
    print("FORMATION PASS",labels,flush=True)


if __name__=="__main__":
    parser=argparse.ArgumentParser()
    parser.add_argument("--eula",type=Path,required=True)
    parser.add_argument("--armor",nargs="+",choices=["medic","shield"])
    args=parser.parse_args()
    test(args.eula,args.armor or ["medic","shield"])
