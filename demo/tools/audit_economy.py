"""Reconcile CSVs independently of the JS simulation. Run after long_economy.py."""
import csv
import json
import math
from collections import Counter, defaultdict
from pathlib import Path
from statistics import mean

ROOT = Path(__file__).resolve().parents[2]
OUT = ROOT/"outputs/daily-study/economy"
def table(name):
    with (OUT/(name+".csv")).open(encoding="utf8") as f:
        return list(csv.DictReader(f))


def replay():
    ledger, daily, lots, people = map(table, ("ledger","daily","auction","players"))
    data = json.loads((OUT/"mid-61001.json").read_text(encoding="utf8"))
    catalog = {v["key"]:v["price"] for v in json.loads(
        (ROOT/"code/src/main/resources/contribution/cosmetics.json").read_text(encoding="utf8"))}
    bids, posted, locked = {}, {}, {}
    bought = set()
    cash, flows = Counter(), Counter()
    previous, days = {}, Counter()
    by_day = defaultdict(list)
    for line in ledger:
        by_day[int(line["day"])].append(line)
    # The market can issue dividends and redemptions at one instant. Check the grouped result.
    adjusted = Counter()
    issued = sunk = market = turnover = 0
    for d, sessions in enumerate(data["days"],1):
        expected = {}
        for s in sessions:
            i = s["i"]
            if s["minutes"] * 60 >= data["minimum"]:
                days[i] = days[i]+1 if previous.get(i)==d-1 else 1
                previous[i] = d
                expected[i] = data["cycle"][(days[i]-1)%len(data["cycle"])]
        got = {}
        for row in by_day[d]:
            i,k,amount,ref = int(row["player"]),row["type"],int(row["delta"]),row["ref"]
            cash[i] += amount
            flows[k] += amount
            assert cash[i] >= 0
            if k in ("stockExit","stockDividend"):
                adjusted[i] = int(row["cash"])
            else:
                assert cash[i] == int(row["cash"]), (d,i,k,cash[i],row)
            if k == "checkin":
                assert i not in got
                got[i] = amount
            if k in ("activity","daily","checkin","event"):
                issued += amount
            elif k.startswith("stock"):
                market += amount
            elif k in ("shop","fun","postFee"):
                sunk -= amount
                if k=="postFee":assert -amount == math.ceil(posted[ref][1]/10)
                if k=="shop":
                    assert (i,ref) not in bought and -amount==catalog[ref]
                    bought.add((i,ref))
            elif k=="post":
                assert ref not in posted
                posted[ref]=(i,-amount)
            elif k in ("commission","jobReturn"):
                owner,price=posted.pop(ref)
                assert amount==price and (i==owner)==(k=="jobReturn")
            elif k=="overbid":
                assert locked.pop(ref)==(i,amount)
            elif k=="bid":
                bid=-amount
                prev=bids.get(ref,0)
                assert ref not in locked and (i,ref) not in bought
                assert bid >= ((prev*101+99)//100 if prev else (catalog[ref]+1)//2)
                bids[ref]=bid
                locked[ref]=(i,bid)
            elif k=="auctionWin":
                price,item=ref.split(":",1)
                assert amount==0 and locked.pop(item)==(i,int(price))
                assert (i,item) not in bought
                bought.add((i,item))
                sunk+=int(price)
                turnover+=int(price)
            else:
                raise AssertionError(k)
        assert got==expected
        assert all(cash[i]==v for i,v in adjusted.items())
        adjusted.clear()
        if d%3==0:
            bids.clear()
            assert not locked
        frozen=sum(v for _,v in [*posted.values(),*locked.values()])
        assert sum(cash.values()) + frozen == issued-sunk+market
        line=daily[d-1]
        assert list(map(int,[line[k] for k in ("issued","sinks","stockNet","cash","escrow","turnover")])) == [
            issued,sunk,market,sum(cash.values()),frozen,turnover]
    assert all(cash[int(p["player"])]==int(p["cash"]) for p in people)
    assert sum(int(p["owned"]) for p in people)==len(bought)
    assert turnover==sum(int(x["price"]) for x in lots)
    assert len(lots)==len(daily)//3*6
    for k in range(0,len(lots),6):
        assert len({x["item"] for x in lots[k:k+6]})==6
    return dict(lines=len(ledger),days=len(daily),lots=len(lots),cash=sum(cash.values()),
                turnover=turnover,owned=len(bought),flows=flows)


def daily_audit(runs):
    """Independent day/key calculations. Every active commission is in the denominator."""
    summary = {}
    checks = defaultdict(Counter)
    for (band, seed) in sorted({(r["band"], r["seed"]) for r in runs}):
        tape = json.loads((OUT / f"{band}-{seed}.json").read_text(encoding="utf8"))
        goals = sum(tape["goals"], [])
        counts = Counter()
        for day, visits in enumerate(tape["days"], tape["epoch"]):
            offered = []
            for i, group in enumerate(tape["goals"]):
                first = (day + i) % len(group)
                other = (first + len(group)//2) % len(group)
                offered.append((group[first], group[other]))
            assert len({x[0] for pair in offered for x in pair}) == 6
            for v in visits:
                actions, after = v["actions"], v["after"]
                assert all(0 <= n <= actions[key] for key, n in after.items())
                if v["delay"] >= v["minutes"]:
                    assert not any(after.values())
                    counts["gone"] += 1
                if band == "mid":
                    for goal, key, need in goals:
                        if actions.get(key, 0) >= need:
                            checks[goal]["qualified"] += 1
                        if after.get(key, 0) >= need:
                            checks[goal]["after"] += 1
                for i, (first, other) in enumerate(offered):
                    if actions.get(first[1], 0) * 2 >= first[2]:
                        counts["half"] += 1
                        break
                first_hit = any(actions.get(g[1], 0) >= g[2] for g, _ in offered)
                second = [actions.get(g[1], 0) >= g[2] for _, g in offered]
                counts["three"] += first_hit
                counts["four"] += first_hit or second[day % 3]
                counts["base"] += first_hit or any(second)
                counts["visits"] += 1
        for r in runs:
            if (r["band"], r["seed"]) != (band, seed):
                continue
            stats = r["dailyStats"]
            k = r["mode"] if r["mode"] in ("three", "half", "four") else "base"
            assert stats["visits"] == counts["visits"] == r["observations"]
            assert stats["matched"] == counts[k] == stats["visits"] - r["unmatched"]
            assert stats["done"] <= stats["matched"] - stats["blocked"]
            assert stats["done"] + stats["failed"] == stats["accepted"] <= stats["opened"]
            assert stats["late"] <= stats["failed"]
            assert stats["left"] <= counts["gone"]
            assert stats["opened"] <= stats["visits"] - counts["gone"]
            assert sum(stats["roles"].values()) == stats["done"] == r["flows"].get("daily", 0)/5
    if len({r["seed"] for r in runs}) >= 10 and runs[0]["days"] >= 728:
        assert len(checks) == 33 and all(c["after"] > 0 for c in checks.values())
    for band in ("low","mid","high","stable"):
        old = {r["seed"]:r for r in runs if r["band"]==band and r["mode"]=="three"}
        diff = defaultdict(list)
        for r in runs:
            if r["band"] != band or r["mode"] != "base":
                continue
            other = old[r["seed"]]
            for k in ("issued","cash","sunk","completed","won"):
                diff[k].append(r[k]-other[k])
            for k in ("matched","done","failed"):
                diff[k].append(r["dailyStats"][k]-other["dailyStats"][k])
        summary[band]={k:[min(v),round(mean(v),2),max(v),sum(x>0 for x in v)] for k,v in diff.items()}
    return dict(goalCoverage=checks, dailyChange=summary)


def summarize():
    scenarios=defaultdict(list)
    rows=json.loads((OUT/"results.json").read_text(encoding="utf8"))
    for r in rows:
        assert r["cash"]+r["locked"]==r["initial"]+r["issued"]-r["sunk"]+r["market"]
        assert r["cash"]==r["initial"]+sum(r["flows"].values())
        assert r["contested"]<=r["won"]<=r["closed"]
        scenarios[r["band"]+"-"+r["mode"]].append(r)
    summary={}
    for key, runs in scenarios.items():
        metrics={k:round(mean(r[k] for r in runs),4) for k,v in runs[0].items()
                 if k!="seed" and isinstance(v,(int,float))}
        for field in runs[0]["dailyStats"]:
            if field != "roles":
                metrics["task_"+field] = round(mean(r["dailyStats"][field] for r in runs), 2)
        for role in sorted({role for r in rows for role in r["dailyStats"]["roles"]}):
            metrics["role_"+role] = round(mean(r["dailyStats"]["roles"].get(role,0) for r in runs),2)
        metrics.update({label:round(mean(r["activity"][window][0] for r in runs),2)
                        for label,window in zip(("dau","wau","mau"),("1","7","30"))})
        for flow in sorted(set().union(*(r["flows"] for r in rows))):
            metrics["flow_"+flow]=round(mean(r["flows"].get(flow,0) for r in runs),2)
        metrics["minCash"]=min(r["cash"] for r in runs)
        metrics["maxCash"]=max(r["cash"] for r in runs)
        metrics["meanNetMarked"]=round(mean(r["market"]+r["marked"] for r in runs),2)
        summary[key]=metrics
    with (OUT/"summary.csv").open("w",encoding="utf8",newline="") as f:
        writer=csv.DictWriter(f,fieldnames=["scenario",*summary["mid-base"]])
        writer.writeheader()
        for key,row in summary.items():writer.writerow(dict(scenario=key,**row))
    paired={}
    base=scenarios["mid-base"]
    for scenario in ("old","noAuction","noStock","event","save","collect","mature"):
        other={r["seed"]:r for r in scenarios["mid-"+scenario]}
        paired[scenario]={}
        for metric in ("won","turnover","contested","buyers","owned","sunk","cash"):
            diffs=[r[metric]-other[r["seed"]][metric] for r in base]
            paired[scenario][metric]=[min(diffs),mean(diffs),max(diffs),sum(x>0 for x in diffs)]
    curve=[]
    for group in zip(*(r["checkpoints"] for r in base)):
        curve.append([round(mean(values),2) for values in zip(*group)])
    trends={k:[[group[0][0],*[round(mean(item[i] for item in group),2) for i in (2,3,5)]]
              for group in zip(*(r["checkpoints"] for r in runs))] for k,runs in scenarios.items()}
    return dict(**daily_audit(rows),trends=trends,runs=len(rows),days=sum(r["days"] for r in rows),summary=summary,paired=paired,curve=curve)


if __name__ == "__main__":
    report=dict(sample=replay(), **summarize())
    (OUT/"audit.json").write_text(json.dumps(report,ensure_ascii=False,indent=2),encoding="utf8")
    dest=ROOT/"demo/reports"
    dest.mkdir(exist_ok=True,parents=True)
    template=Path(__file__).with_name("long-dashboard.html").read_text(encoding="utf8")
    payload=json.dumps(report,ensure_ascii=False,separators=(",",":"))
    (dest/"long-economy.html").write_text(template.replace("__REPORT__",payload),encoding="utf8")
    (dest/"long-economy.json").write_text(json.dumps(report,ensure_ascii=False,indent=2),encoding="utf8")
    print("ECONOMY_AUDIT_PASS",report["runs"],report["days"],report["sample"])
