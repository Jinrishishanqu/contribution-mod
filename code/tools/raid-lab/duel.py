"""Pack-only UI. Console sets up repeatable positions and inserts a temporary wall.
The test client uses normal movement keys and fully charged melee swings. No /damage.
"""

import casting
import argparse
import time
from pathlib import Path
from lab import verify_raid_server, client, command, log, prepare, server, stage, check_receipts
from workshop import Trial

BOSS = "@e[tag=contribution.raid.boss,limit=1]"


def test(eula):
    work, runtime, probe = prepare("duel-")
    sd, cd = stage(work, runtime, probe, eula, window="1440x900@3")
    casting.install(sd, runtime)
    with server(sd) as back, client(cd) as c:
        c.at(8.5, 81, 12.5, timeout=260)
        c.until(lambda t: t.startswith("- ") and len(t.split()) >= 7)
        time.sleep(3)
        c.maximize()
        trial = Trial(back, c)
        trial.deploy()
        trial.select(0)
        c.interval = 0.03
        trial.tp(520, -5)
        time.sleep(2)

        def cast(distance):
            command(back, f"tp {BOSS} 520.5 81 -27.5 180 0")
            command(back, f"tp RailFox 520.5 81 {-27.5-distance} 0 12")
            c.at(520.5, 81, -27.5 - distance, timeout=10)
            warning = c.until(lambda m: " · 蓄力" in m, "mobs", 8)
            print("CAST", warning[:92], flush=True)
            return warning

        def unhurt(hp, reason="收招"):
            c.until(lambda m: reason + " · 破绽" in m, "mobs", 7)
            current = c.input("status")
            assert float(current.split()[5]) >= hp, current
            c.until(lambda v: "tell_" not in v, "scene", 3)
            print("AFTER", current[:97], flush=True)
            trial.tp(520, -5)
            time.sleep(5.15)

        hp = float(c.input("status").split()[5])
        assert "卸货冲击" in cast(3.25)
        c.input("walk 515.5 -30.75")
        c.until(lambda v: float(v.split()[2]) < 516.5, timeout=4)
        c.until(lambda v: v == "stopped", "movement", 6)
        unhurt(hp)
        # Wall is placed after the strip has locked, with the player still in its area.
        hp = float(c.input("status").split()[5])
        assert "轨道冲车" in cast(4.5)
        command(back, "fill 519 81 -30 521 83 -30 minecraft:stone")
        c.until(lambda v: "stone" in v, "peek 520 82 -30", 4)
        c.input("shot blocked")
        unhurt(hp, "撞停")
        command(back, "fill 519 81 -30 521 83 -30 minecraft:air")
        c.until(lambda v: "air" in v, "peek 520 82 -30", 5)
        assert "卸货冲击" in cast(1.65)
        for _ in range(4):
            shot = c.until(lambda s: s.startswith("strike ") or "施法打断" in s, "strike", 4)
            print("HIT", shot[:110], flush=True)
            if "施法打断" in shot:
                break
            time.sleep(0.2)
            view = c.input("mobs")
            if "施法打断" in view:
                break
        actors = c.until(lambda m: "施法打断" in m, "mobs", 3)
        print("INTERRUPTED", actors[:122], flush=True)
        c.until(lambda v: "tell_" not in v, "scene", 3)
        c.input("shot interrupted")
        trial.extract()
        c.input("close")
        time.sleep(0.5)
        assert not c.input("read")
    rows = check_receipts(sd, ["EXTRACTED"])
    assert rows[0]["counters"] == 1, rows
    verify_raid_server(sd)
    print("DUEL PASS: dodged with movement, blocked behind cover, interrupted in melee", flush=True)


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--eula", required=True, type=Path)
    test(parser.parse_args().eula)
