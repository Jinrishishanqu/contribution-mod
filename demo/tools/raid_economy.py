"""Compare expedition wallets over the existing small-server attendance model.

Generate routes first with code/run-gradle.ps1 exportRaidEconomy --offline.
The JVM plays the shipping mission, loot and extraction logic. This file only models
choices between matches and assumes survival probabilities, not actual human ability.
"""
from collections import Counter
from dataclasses import dataclass, field
from pathlib import Path
import argparse
import json
import random
import statistics

from long_economy import DAYS, PLAYERS, ROOT, roster

ROUTES = ROOT / "code/build/reports/raid/routes.txt"
REPORT = ROOT / "demo/reports/raid-economy.json"
# Frozen pre-balance quote sheet. New goods still use their live price.
BASE = dict(zip("cable bolt belt rust fuse seal ticket spool gauge valve clamp shard gear rotor die relay radio pump lens solenoid cell motor pcb watch chip drive crystal gyro core cache badge compass record blueprint".split(),
                [35,40,45,50,50,55,40,60,65,65,70,70,80,85,95,95,100,110,115,125,135,145,160,180,200,215,245,260,315,375,440,480,540,620],strict=True))
LOADOUTS = [
    ("repel","scout","bandage","sprint"),
    ("spark","runner","shield","coil"),
    ("echo","firefighter","bandage","veil"),
    ("rail","bulwark","blast","shield")
]


def load():
    buy, sale, kind = {}, {}, {}
    data=[[],[],[]]
    for line in ROUTES.read_text(encoding="utf8").splitlines():
        key,*r=line.split()
        if key=="exchange":
            cost,value,first_bonus=map(int,r)
        elif key=="item":
            item,typ,price,quote=r
            kind[item]=typ
            buy[item]=int(price)
            sale[item]=int(quote)
        elif key=="run":
            route,bonus,*loot=r
            assert 0<len(loot)<=10 and all(i in sale for i in loot)
            data[int(route)].append((int(bonus),loot))
    assert set(BASE) <= set(sale) and min(map(len,data))>=1000
    assert all(buy[item]>sale[item] for item in buy if buy[item])
    return buy, sale, kind, data, cost, value, first_bonus


def quotes(live,policy):
    result=live.copy()
    for it,q in BASE.items():
        if policy=="initial":
            result[it]=q
        elif policy=="half":
            result[it]=round(q*.5)
        elif policy=="taper":
            result[it]=int(round((q*.65 if q<=70 else 45.5+(q-70)*.29 if q<420 else 135+(q-420)*.22)/5)*5)
    return result


@dataclass
class Player:
    interest: float
    skill: float
    choice: int
    collector: bool
    spends: bool
    wallet: int=0
    exchanges: set=field(default_factory=set)
    held: set=field(default_factory=set)
    archive: set=field(default_factory=set)
    runs: int=0
    wins: int=0
    paid: int=0
    first_paid: int=0
    funds: int=0
    inflow: int=0
    expenses: int=0
    high: int=0


def pct(a,p):
    return sorted(a)[min(len(a)-1,int(len(a)*p))] if a else 0


def replay(seed,band,policy,rates,offset=0,interest=1,allow=True):
    buy,live,kind,data,cost,value,first_bonus=rates
    price=quotes(live,policy)
    rng=random.Random(seed+942201)
    players=[Player(rng.uniform(.18,.75),rng.uniform(-.07,.065),rng.randrange(4),
                    rng.random()<.48,rng.random()<.55) for i in range(PLAYERS)]
    activity=list(roster(seed,band,DAYS))
    stats=Counter()
    for day,active in enumerate(activity):
        for i in active:
            p=players[i]
            # A small legacy balance proxy. Only the contribution spent on exchanges is reported.
            if rng.random()<.68: p.funds+=1
            if rng.random()>=p.interest*interest: continue
            for _ in range(1+int(rng.random()<.55)+int(rng.random()<.18)):
                # Every comparison uses the same preferences, route rolls, encounters and uses.
                exchange,route_roll,roll,first,second,mode=(rng.random() for k in range(6))
                week=day//7
                if allow and p.spends and exchange<.48 and p.funds>=cost and week not in p.exchanges and p.wallet<200 and len(p.held)<2:
                    p.funds-=cost
                    p.wallet+=value
                    p.exchanges.add(week)
                    stats["exchanges"]+=1
                route=0 if route_roll<(.65 if p.runs<4 else .29) else 1 if route_roll<(.96 if p.runs<4 else .81) else 2
                bonus,loot=rng.choice(data[route])
                preferred=LOADOUTS[p.choice]
                for g in preferred:
                    if g not in p.held and p.wallet>=buy[g]:
                        p.wallet-=buy[g]
                        p.expenses+=buy[g]
                        p.held.add(g)
                assert p.wallet>=0 and len(p.held)<=4
                if preferred[0] in p.held or preferred[1] in p.held:
                    p.paid+=1
                    if not p.first_paid: p.first_paid=p.runs+1
                p.runs+=1
                stats["runs"]+=1
                chance=(.80,.56,.36)[route]+p.skill+offset+min(p.runs/300,.055)
                chance+=.045*(preferred[0] in p.held)+.055*(preferred[1] in p.held)
                chance+=.025*(preferred[2] in p.held)+.02*(preferred[3] in p.held)
                # Higher risk for PvP and a separate low-risk cooperative assumption.
                chance+=-.125 if mode<.16 else .04 if mode<.4 else 0
                if roll>min(.96,max(.10,chance)):
                    p.held.clear()
                    continue
                if first<.71: p.held.discard(preferred[2])
                if second<.53: p.held.discard(preferred[3])
                income=bonus+(first_bonus if policy=="live" and not p.wins else 0)
                p.wins+=1
                for it in loot:
                    if kind[it]=="RELIC" and p.collector and it not in p.archive:
                        p.archive.add(it)
                    elif it=="bandage" and it in preferred and it not in p.held:
                        p.held.add(it)
                    else:
                        income+=price[it]
                p.wallet+=income
                p.inflow+=income
                p.high=max(p.high,p.wallet)
    n=stats["runs"]
    income=sum(p.inflow for p in players)
    exchanged=stats["exchanges"]*value
    spent=sum(p.expenses for p in players)
    assert all(p.wallet==p.inflow+len(p.exchanges)*value-p.expenses and p.wallet>=0 for p in players)
    assert income+exchanged-spent==sum(p.wallet for p in players)
    regular=[p.wallet for p in players if p.runs>=35]
    longest=sorted(players,key=lambda p:p.runs,reverse=True)[:5]
    def uniques(span):
        return statistics.mean(len(set().union(*activity[k:k+span])) for k in range(0,len(activity)-span+1,span))
    return dict(dau=uniques(1),wau=uniques(7),mau28=uniques(28),runs=n,
                success=sum(p.wins for p in players)/n,paid=sum(p.paid for p in players)/n,
                paid_in_5=statistics.mean(0<p.first_paid<=5 for p in players if p.runs>=5),
                game_in=income,from_exchange=exchanged,spent=spent,per_run=(income+exchanged-spent)/n,
                net=income+exchanged-spent,sink=spent/(income+exchanged),contribution=stats["exchanges"]*cost,
                regular_p50=pct(regular,.5),regular_p90=pct(regular,.9),richest=max(p.wallet for p in players),
                top5_avg=statistics.mean(p.wallet for p in longest),
                regular_count=len(regular))


def main():
    parser=argparse.ArgumentParser()
    parser.add_argument("--seeds",type=int,default=16)
    parser.add_argument("--out",type=Path,default=REPORT)
    args=parser.parse_args()
    rates=load()
    _,live,_,data,cost,value,first_bonus=rates
    rows=[]
    cases=[("mid",p,0,1,True) for p in ("initial","half","taper","live")]
    cases.extend([("low","live",0,.75,True),("high","live",0,1.15,True),("mid","live",-.15,1,True),
                  ("mid","live",.15,1,True),("mid","live",0,1,False)])
    for band,policy,offset,interest,allow in cases:
        samples=[replay(20341+n,band,policy,rates,offset,interest,allow) for n in range(args.seeds)]
        avg={k:round(statistics.mean(s[k] for s in samples),4) for k in samples[0]}
        row=dict(band=band,policy=policy,offset=offset,interest=interest,exchange=allow,**avg)
        rows.append(row)
        print(band,policy,offset,allow,*[round(avg[k],3) for k in ("runs","success","paid","paid_in_5","sink","per_run","regular_p50","regular_p90","contribution")])
    routes={p:[round(statistics.mean(b+sum(quotes(live,p)[g] for g in bag) for b,bag in pool),1)
                for pool in data] for p in ("initial","half","taper","live")}
    print("Route means",routes)
    payload=dict(players=PLAYERS,days=DAYS,seeds=args.seeds,first_seed=20341,exchange=[cost,value],first_extraction=first_bonus,
                 route_samples=list(map(len,data)),full_resale_routes=routes,scenarios=rows)
    args.out.parent.mkdir(exist_ok=True,parents=True)
    args.out.write_text(json.dumps(payload,indent=2,ensure_ascii=False)+"\n",encoding="utf8")


if __name__=="__main__":
    main()
