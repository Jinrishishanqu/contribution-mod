"""Real 26.3 actions in a disposable solo arena. No account fixtures, no injected items.
Farm and sell the depot core via the public UI. Use a raised strip, then reset and position
two of the run's real patrols for input comparisons without affecting the core route.
"""
import argparse
import time
from pathlib import Path

from lab import check_receipts, client, command, log, prepare, server, stage
from search import slots
from workshop import Trial


LOADOUTS = {
    "forge": ("炽铁斧", 240),
    "anchor": ("锚钩", 320),
    "gale": ("风痕刃", 255),
    "echo": ("回声弓", 280),
    "rail": ("磁轨弩", 410),
    "bloom": ("灼日弓", 350),
    "tow": ("牵潮弓", 295),
    "silence": ("静弦弩", 365),
    "rain": ("雨鸣弓", 260),
    "wasp": ("蜂巢弩", 340),
    "spark": ("电弧剑", 270),
    "frost": ("霜切", 300),
    "siphon": ("汲能刃", 340),
}
PLATE = {"parasol": ("登阁衣", 220), "runner": ("信使装", 240), "fire": ("防火装", 290)}
ONE = "@e[tag=post1,limit=1]"
TWO = "@e[tag=post2,limit=1]"


class Armory(Trial):
    def send(self, text):
        command(self.back, text)

    def hint(self, label):
        message = self.c.until(lambda msg: label in msg, "overlay", 5)
        print("OBSERVED", message, flush=True)
        return message

    def lane(self):
        self.send("fill 502 94 16 542 94 42 minecraft:smooth_stone")
        self.tp(520, 35, 95)
        self.c.until(lambda s: "smooth_stone" in s, "peek 520 94 35", 10)
        for tag in ("post1", "post2"):
            self.send("tag @e[type=minecraft:husk,tag=!post1,tag=!contribution.raid.boss,tag=!contribution.raid.elite,limit=1] add " + tag)
        for unit in (ONE, TWO):
            self.send("data merge entity " + unit + " {NoAI:1b}")
            self.send("attribute " + unit + " minecraft:max_health base set 80")
            self.send("data merge entity " + unit + " {Health:80f}")
        self.c.interval = .055
        self.place(ONE, 33)
        self.place(TWO, 26)
        self.select(0)
        self.c.input("look 180 8")
        self.c.until(lambda s:"巡检员" in s,"mobs",10)

    def place(self, unit, z, x=520):
        self.send(f"tp {unit} {x+.5} 95 {z+.5}")
        self.c.until(lambda s: any(abs(float(t.split()[-1])-z-.5)<.36 and abs(float(t.split()[-3])-x-.5)<.36 and t.startswith("巡检员 ") and t.split()[-2]=="95.0" for t in s.splitlines()), "mobs", 8)

    def swing(self):
        self.c.until(lambda s:s.startswith("strike 巡检员"), "strike", 6)
        time.sleep(.22)

    def armor(self, key):
        c=self.c
        self.select(8)
        c.input("use")
        c.visible("行动携行袋",10)
        c.input("close")
        time.sleep(.5)
        if key=="runner":
            for x in (505.5, 539.5):
                c.input(f"walk {x} 35.5")
                c.until(lambda t:t=="stopped","movement",18)
                time.sleep(.7)
        if key=="fire":
            self.send("effect clear RailFox minecraft:resistance")
            self.send("damage RailFox 2 minecraft:on_fire")
        c.input("sneak yes")
        time.sleep(.6)
        c.input("use")
        self.hint({"parasol":"收伞","runner":"疾跑","fire":"喷淋"}[key])
        if key=="parasol":
            c.until(lambda s:"slow_falling" not in s,"effects",5)
            assert "jump_boost" in c.input("effects")
            time.sleep(1.65)
            c.input("use")
            self.hint("开伞")
            c.until(lambda s:"slow_falling" in s,"effects",4)
        elif key=="runner":
            assert float(c.input("stats").split()[-1])>.144
        else:
            c.input("use")
            self.hint("还需")
        c.input("sneak no")
        time.sleep(.5)
        self.select(0)
        self.tp(520,35,95)

    def combat(self, key):
        c=self.c
        if key=="forge":
            self.swing()
            self.hint("1/2")
            self.place(ONE,33)
            self.swing()
            self.hint("右键喷焰")
            c.input("look 0 0")
            time.sleep(.4)
            c.input("use")
            self.hint("保留炉温")
            self.place(TWO,31,521)
            c.input("look 180 8")
            time.sleep(.4)
            c.input("use")
            self.hint("命中 2 名守卫")
            c.picture("forge")
            c.input("use")
            self.hint("还需")
        elif key=="anchor":
            self.place(ONE,28)
            self.send(f"data merge entity {ONE} {{NoAI:0b}}")
            self.send("effect give "+ONE+" minecraft:slowness 30 8 true")
            c.input("look 180 4")
            time.sleep(.5)
            c.input("use")
            self.hint("牵回")
            c.until(lambda s:any(t.startswith("巡检员 ") and float(t.split()[-1])>29.7 and float(t.split()[-2])>94 for t in s.splitlines()),"mobs",5)
            c.input("use")
            self.hint("还需")
        elif key=="gale":
            c.input("use")
            self.hint("命中后")
            self.swing()
            self.hint("落地右键")
            c.input("use")
            c.until(lambda t:float(t.split()[4])>36.6,timeout=4)
            c.until(lambda t:"slow_falling" in t,"effects",3)
        elif key=="echo":
            self.select(1)
            for _ in range(2):
                self.place(ONE,28)
                c.input("look 180 2")
                time.sleep(.3)
                c.input("hold-use yes")
                time.sleep(1.28)
                c.input("hold-use no")
                time.sleep(.56)
            self.hint("返还")
            assert slots(c)[9]==(35,"巡检箭"),slots(c)
        elif key in ("rail","wasp","silence","rain","bloom","tow"):
            self.select(1)
            c.until(lambda s:"[contribution:raid/"+key+"]" in s,"issued",6)
            assert slots(c)[9]==(36,"巡检箭")
            c.input("look 180 2")
            time.sleep(.35)
            c.input("hold-use yes")
            c.until(lambda s:int(s)>=15,"draw",6)
            c.picture("draw-"+key)
            time.sleep(.18)
            c.input("hold-use no")
            c.until(lambda s:int(s)==0,"draw",6)
            if key in ("rail","wasp","silence"):
                c.until(lambda s:s=="true","charged",7)
                assert slots(c)[9]==(35,"巡检箭"),slots(c)
                c.picture("charged-"+key)
                c.input("use")
                c.until(lambda s:s=="false","charged",6)
            time.sleep(.45)
            assert slots(c)[9]==(35,"巡检箭"),slots(c)
            def harmed(rows):
                return [float(t.split()[-4]) for t in rows.splitlines() if t.startswith("巡检员 ")
                    and t.split()[-2]=="95.0" and float(t.split()[-4])<80]
            expect=2 if key=="rail" else 1
            result=c.until(lambda s:len(harmed(s))>=expect,"mobs",6)
            print("RANGE HIT",key,harmed(result),"arrows",slots(c)[9],flush=True)
        elif key=="spark":
            self.swing()
            self.place(ONE,31)
            self.place(TWO,33)
            self.swing()
            self.hint("电弧回跳")
            health=[float(t.split()[-4]) for t in c.input("mobs").splitlines() if t.startswith("巡检员 ") and t.split()[-2]=="95.0"]
            assert len(health)==2 and max(health)-min(health)>3,health
        elif key=="frost":
            self.swing()
            self.place(ONE,33)
            self.swing()
            self.hint("冻住")
        elif key=="siphon":
            self.send("effect clear RailFox minecraft:resistance")
            self.send("damage RailFox 8 minecraft:generic")
            time.sleep(.7)
            hp=float(c.input("status").split()[5])
            assert hp<19,hp
            self.swing()
            self.place(ONE,33)
            self.swing()
            self.hint("汲能")
            assert float(c.input("status").split()[5])>=hp+2.8
        print("WEAPON PASS",key,flush=True)

    def cash(self):
        self.send("effect give RailFox minecraft:resistance 120 4 true")
        self.core()
        self.extract()
        self.sell()
        status=self.c.input("status")
        score=int(status.split()[-1])
        self.trades.append(("SELL",140))
        return score

    def run_cases(self, keys, plate):
        self.start()
        self.trades=[]
        c=self.c
        cash=0
        matches=0
        for i,key in enumerate(keys):
            items=[LOADOUTS[key]]
            if i==0 and plate:
                items.append(PLATE[plate])
            while cash<sum(t[1] for t in items):
                if cash:
                    c.input("close")
                self.deploy()
                cash=self.cash()
                matches+=1
            for label,cost in items:
                self.equip(label)
                self.trades.append(("BUY",-cost))
                cash-=cost
            c.input("close")
            self.deploy()
            matches+=1
            self.send("effect give RailFox minecraft:resistance 150 4 true")
            self.lane()
            if i==0 and plate:
                self.armor(plate)
            self.combat(key)
            self.send("fill 502 94 16 542 94 42 minecraft:air")
            cash=self.cash()
            # Combat movement, armor effects and attributes never persist at the hub.
            assert "slow_falling" not in c.input("effects")
        c.input("close")
        return matches


def test(eula,keys,plate):
    work,runtime,probe=prepare("armory-")
    sd,cd=stage(work,runtime,probe,eula)
    with server(sd) as back, client(cd) as c:
        trial=Armory(back,c)
        matches=trial.run_cases(keys,plate)
    rows=check_receipts(sd,["EXTRACTED"]*matches,trial.trades)
    assert all(r["carried"]==1 and r["core"] for r in rows),rows
    expected=sum(k in ("forge","gale","anchor") for k in keys) + (2 if plate=="parasol" else 1 if plate else 0)
    assert sum(e["maneuvers"] for e in rows)==expected,rows
    assert "ERROR]" not in log(sd/"console.log")
    print("ARMORY PASS",keys,plate,expected,flush=True)


if __name__=="__main__":
    parser=argparse.ArgumentParser()
    parser.add_argument("--eula",required=True,type=Path)
    parser.add_argument("--weapons",choices=list(LOADOUTS),nargs="+")
    parser.add_argument("--plate",choices=list(PLATE))
    args=parser.parse_args()
    test(args.eula,args.weapons or list(LOADOUTS),args.plate)
