"""Buy one ward normally and force the identical opening of a gantry fight twice.
Console commands position both parties on a small flat fixture and reset pre-test effects.
No resistance, repeat purchases or mitigation between the melee and the charged hit.
"""
import argparse
import json
import time
from pathlib import Path

import casting
from counters import Fight
from bestiary import prepare_post
from lab import check_receipts, client, prepare, server, stage, verify_raid_server


class Protection(Fight):
    key = "depot"

    def challenge(self, use_ward):
        self.deploy()
        c = self.c
        c.interval = .032
        self.send("effect give RailFox minecraft:resistance 30 4 true")
        _, at = prepare_post(self, "gantry")
        c.input("watch-casts gantry")
        self.send(at+"tp RailFox ~ ~ ~-3.15 0 15")
        self.saw("落钩 · 蓄力", 15)
        self.saw(" · 破绽")
        self.send("effect clear RailFox")
        self.send(at+"tp RailFox ~ ~ ~-2 0 -18")
        if use_ward:
            self.select(3)
            c.input("use")
            print("CAST", c.until(lambda s: "已使用 护身纸符" in s, "overlay", 3), flush=True)
        before = float(c.input("status").split()[5])
        hurt = c.until(lambda s: float(s.split()[5]) < before, "status", 5)
        contact = float(hurt.split()[5])
        assert 0 < before-contact <= 3.01, hurt
        self.send(at+"tp RailFox ~ ~ ~-4.25 0 12")
        # The first attack also ends in 收招. Clear its observation before the second cast.
        c.input("watch-casts gantry")
        self.saw("砧压 · 蓄力", 10)
        locked = float(c.input("status").split()[5])
        if use_ward:
            c.until(lambda s: "护身纸符抵消了砧压" in s, "overlay", 6)
        self.saw("收招 · 破绽")
        time.sleep(.25)
        after = float(c.input("status").split()[5])
        observation = dict(ward=use_ward, full=before, contact=contact, locked=locked, after=after,
                           overlay=c.input("overlay"), casts=c.input("casts").splitlines())
        print("WARD", observation, flush=True)
        c.input("shot ward-"+("active" if use_ward else "control"))
        assert (after >= locked) == use_ward, observation
        c.input("stop-casts")
        self.send("effect give RailFox minecraft:resistance 90 4 true")
        self.extract()
        c.input("close")
        return observation


def test(eula):
    work,runtime,probe = prepare("protection-")
    sd,cd = stage(work,runtime,probe,eula)
    casting.install(sd,runtime,1)
    with server(sd) as back, client(cd) as c:
        trial = Protection(back,c)
        trial.start()
        trial.send("gamerule minecraft:natural_health_regeneration false")
        trial.deploy()
        trial.send("effect give RailFox minecraft:resistance 120 4 true")
        trial.core()
        trial.extract()
        trial.sell()
        trial.equip("护身纸符")
        c.input("close")
        try:
            rows = [trial.challenge(True), trial.challenge(False)]
        except (AssertionError, TimeoutError):
            report = {q: c.input(q) for q in ("cast-log","casts","rigs","scene","status","overlay")}
            (work/"failed.json").write_text(json.dumps(report,ensure_ascii=False,indent=2),"utf8")
            raise
        (work/"ward.json").write_text(json.dumps(rows,ensure_ascii=False,indent=2),"utf8")
    verify_raid_server(sd)
    encounters = []
    check_receipts(sd, ["EXTRACTED"]*3, [("SELL",140),("BUY",-70)], contacts=encounters)
    # The first hit, resisted by the test effect, still counts as a damage attempt.
    # The identical second cast only counts for the unprotected player.
    ward, control = encounters[-2:]
    assert all(e["boss"] == "gantry" and e["boss_near"] and e["boss_targets"] == 2
               for e in (ward, control)), encounters
    assert control["boss_exposed"] == ward["boss_exposed"] + 1, encounters
    print("PROTECTION EXPOSURES", ward["boss_exposed"], control["boss_exposed"], flush=True)
    print("PROTECTION PASS", rows, flush=True)


if __name__=="__main__":
    parser=argparse.ArgumentParser()
    parser.add_argument("--eula",required=True,type=Path)
    test(parser.parse_args().eula)
