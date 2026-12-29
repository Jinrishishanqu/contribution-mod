"""Two players confirm two real kits against one seam, before either can see the result."""
import argparse
import time
from pathlib import Path

from encounters import SITES
from lab import check_receipts, command, log
from landings import DROPS, FREE_GATE, arrival, cache_at
from party import card, tandem
from search import close, opened, quick, slots
from workshop import Trial


def deploy(host, guest, key, contested=False):
    host.input("command raid")
    host.visible("集结大厅", 18)
    host.press("地图", "地图选择")
    host.press(SITES[key][0], "集结大厅")
    host.press("多人集结", "多人集结")
    host.press("创建争夺局" if contested else "创建合作队", "集结队伍")
    guest.input("command raid")
    guest.visible("集结大厅", 18)
    card(guest, "多人集结", "多人集结")
    card(guest, "争夺 · RailFox" if contested else "合作 · RailFox", "集结队伍")
    card(guest, "准备出击", "确认准备")
    card(guest, "确认准备", "集结队伍")
    host.until(lambda s: "核对出发" in s, "buttons", 18)
    host.press("核对出发", "确认全队出发")
    host.press("确认全队出发")
    x, y, z = map(float, arrival(host, key).split()[2:5])
    if contested:
        arrival(guest, key)
    else:
        guest.at(x - 2, y, z, timeout=100)


def test(eula):
    with tandem(eula, "rivals-") as (sd, _, _, back, host, guest):
        deploy(host, guest, "forge")
        command(back, "effect give @a minecraft:resistance 180 4 true")
        pair = [(host, "RailFox", host.press), (guest, "DockCat", Trial(back, guest).pick)]
        for i, (c, player, _) in enumerate(pair):
            x, z = cache_at(*DROPS["forge"][i], True)
            command(back, f"tp {player} {x+.5} 82 {z+.5}")
            c.at(x + .5, 82, z + .5)
            c.until(lambda t: "barrel" in t, f"peek {x} 81 {z}", 15)
            c.input(f"block {x} 81 {z}")
            assert quick(c) == "压力计"
        trial = Trial(back, host)
        if not host.input("near deepslate_copper_ore 81").strip():
            command(back, "tp RailFox 430.5 87 110.5")
            host.until(lambda row: len(row.split())>5 and abs(float(row.split()[2])-430.5)<1,timeout=14)
        x, z = trial.point("deepslate_copper_ore")
        px,py,pz = map(float,host.input("status").split()[2:5])
        command(back, f"tp DockCat {x+.5} 82 {z+.5}")
        guest.at(x + .5, 82, z + .5)
        # Hold nearby patrols still to isolate the transaction from vanilla melee knockback.
        for mob in ("husk","stray","skeleton"):
            command(back, 'execute as @e[type=minecraft:'+mob+',tag=!contribution.raid.boss,tag=!contribution.raid.elite] run data merge entity @s {NoAI:1b}')
        command(back, f"tp RailFox {px} {py} {pz}")
        host.at(px,py,pz)
        for c, _, press in pair:
            c.input("command raid")
            c.visible("行动携行袋", 15)
            press("压力计", "现场改装")

        # Freeze normal world ticking until both confirmations have been sent.
        command(back, "tick freeze")
        time.sleep(.55)
        for _, _, press in pair:
            press("消耗 1 件 · 液压开矿")
        command(back, "tick unfreeze")
        for c, _, _ in pair:
            c.until(lambda s: s.startswith("- "), "status", 12)
            c.until(lambda t: "barrel" in t, f"peek {x} 81 {z}", 12)
        time.sleep(.8)
        kept = [(1, "压力计") in slots(c).values() for c, _, _ in pair]
        assert sum(kept) == 1, kept
        winner, other = (guest, host) if kept[0] else (host, guest)
        winner.until(lambda v: "glowing" in v, "effects", 3)
        assert "glowing" not in other.input("effects")
        for c in (winner, other):
            c.input(f"block {x} 81 {z}")
            opened(c)
        mineral = quick(winner)
        assert not any(i in slots(other) for i in (10,12,14,16))
        close(other)
        print("ONE DRILL", kept, mineral, flush=True)
        u, v = FREE_GATE["forge"]
        command(back, f"tp RailFox {520+u+.1} 81 {8+v+.5}")
        command(back, f"tp DockCat {520+u+.9} 81 {8+v+.5}")
        for c in (host, guest):
            c.visible("已撤离", 40)
            c.input("close")
    rows = check_receipts(sd, ["EXTRACTED"] * 2)
    assert [r["carried"] for r in rows] == [1, 1]
    assert all(r["party"] == 2 for r in rows)
    assert sorted(r["parts"] for r in rows) == [0,1]
    assert sorted(r["parts_value"] for r in rows) == [0,28]
    assert "ERROR]" not in log(sd / "console.log")
    print("RIVALS PASS", flush=True)


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--eula", required=True, type=Path)
    test(parser.parse_args().eula)
