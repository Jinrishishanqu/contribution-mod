"""Paired official-client input trials. The pad, deterministic draw, and final
cleanup are test fixtures. No response during the attack uses a server command.
"""
import argparse
import json
import time
import traceback
from pathlib import Path

import casting
from bestiary import TABLE, prepare_post
from counters import Fight
from lab import client, server, stage, prepare, verify_raid_server, check_receipts, check_feedback, log
from search import slots

CASES = {
    "quartz": ("犁陵", "双角卡住"),
    "sarcophagus": ("回魂", "箱盖压住"),
    "skate": ("涌浪", "浪头落空"),
    "wax": ("烛风", "烛芯熄灭"),
    "spindle": ("抽丝", "丝轴断裂"),
}


def identify(enemy):
    return next((theme, index//2, ("west", "east")[index%2])
                for theme, foes in TABLE.items() for index, spec in enumerate(foes[3:])
                if spec["key"] == enemy)


def hp(c):
    return float(c.input("status").split()[5])


def try_input(fight, key, correct, at):
    c = fight.c
    stage_name = key + ("-success" if correct else "-control")
    fight.select(1 if key == "spindle" else 0)
    before = hp(c)
    start = "-1.68" if key == "sarcophagus" else "-3.15"
    first, counter = CASES[key]
    arrows = slots(c)[9][0] if key == "spindle" else 0
    c.input("watch-casts " + key)
    fight.send(at+"tp RailFox ~ ~ ~"+start+" 0 15")
    fight.saw(first + " · 蓄力", 16)
    body = c.until(lambda s: f" {key}_0" in s, "rigs", 4)
    first_row = next(s.split(" @ ")[1] for s in body.splitlines() if f" {key}_0" in s)
    x, y, z = map(float, first_row.split()[:3])
    if key == "sarcophagus":
        # Same swing in both cases. Only one player is crouching on contact.
        if correct:
            c.input("sneak yes")
            time.sleep(.3)
        c.until(lambda s: s.startswith("strike "), "strike", 3)
    elif not correct:
        # No valid response. Crouching on dry ground must not ride the skate's wave.
        c.input("sneak yes")
    elif key == "quartz":
        c.input(f"walk {x+2.5} {z-3.15}")
        c.until(lambda s: s == "stopped", "movement", 4)
        c.at(x+2.5, y, z-3.15, tolerance=.72, timeout=3)
    elif key == "spindle":
        c.input("look 0 16")
        c.input("hold-use yes")
        c.until(lambda s: int(s) >= 10, "draw", 3)
        c.input("hold-use no")
    elif key == "skate":
        c.until(lambda s: "现在起跳" in s, "overlay", 5)
        c.input("jump yes")
        time.sleep(.25)
        c.input("jump no")
    elif key == "wax":
        c.until(lambda s: "现在疾跑" in s, "overlay", 5)
        c.input("sprint yes")
        c.input(f"walk {x+8.2} {z-3.15}")
    # Only the accepted action should trigger an individual opening.
    fight.saw((counter if correct else "收招")+" · 破绽", 5)
    c.input("halt")
    if key == "skate" and correct:
        c.until(lambda s: "slow_falling" in s, "effects", 1)
    if key == "spindle":
        assert slots(c)[9][0] == arrows - int(correct)
    if not correct and key != "sarcophagus":
        c.until(lambda s: float(s.split()[5]) < before, "status", 2)
    after = hp(c)
    assert not correct or before == after, (before, after)
    if not correct:
        assert counter not in c.input("casts")
    c.input("shot "+stage_name)
    print("ELITE", stage_name, before, "→", after, c.input("overlay"), flush=True)
    return dict(species=key, success=correct, cast=c.input("casts").splitlines(),
                before=before, hp=after)


def test(args):
    work, runtime, probe = prepare("eliteplay-")
    sd, cd = stage(work, runtime, probe, args.eula, modded=args.modded, window="1440x900@3")
    casting.install(sd, runtime)
    data, failed = [], []
    with server(sd) as back, client(cd) as c:
        fight = Fight(back, c)
        fight.start()
        for key in args.cases:
            theme, draw, slot = identify(key)
            for correct in ([True, False] if args.paired else [True]):
                casting.choose(sd, draw)
                fight.deploy_on(theme, args.modded)
                fight.send("time set 3000")
                c.interval = .025
                entity, at = prepare_post(fight, key)
                try:
                    result = try_input(fight, key, correct, at)
                    result["slot"] = slot
                    data.append(result)
                except (TimeoutError, AssertionError, StopIteration) as err:
                    traceback.print_exc()
                    problem = {q: c.input(q) for q in ("casts", "cast-log", "status", "effects",
                                                        "rigs", "overlay", "aim-check")}
                    problem.update(species=key, success=correct, error=str(err))
                    failed.append(problem)
                    print("FAIL", key, problem["casts"], problem["status"], flush=True)
                    (work/"failed.json").write_text(json.dumps(failed, ensure_ascii=False, indent=2), "utf8")
                    c.input("shot "+key+"-failed")
                (work/"tests.json").write_text(json.dumps(data, ensure_ascii=False, indent=2), "utf8")
                for action in ("halt", "jump no", "sneak no", "hold-use no"):
                    c.input(action)
                fight.send("effect give RailFox minecraft:resistance 45 4 true")
                fight.send("damage "+entity+" 200 minecraft:player_attack by RailFox")
                fight.finish()
        if args.export:
            check_feedback(sd, back, len(data) + len(failed))
    verify_raid_server(sd)
    assert not failed, [f["species"] for f in failed]
    contacts = []
    results = check_receipts(sd, ["EXTRACTED"] * len(data), contacts=contacts)
    for trial, metric, contact in zip(data, results, contacts, strict=True):
        slot = trial["slot"]
        assert contact[slot] == trial["species"] and contact[slot+"_near"] and contact[slot+"_down"]
        assert contact[slot+"_targets"] > 0
        trial["counters"] = contact[slot+"_counters"]
        trial["exposed"] = contact[slot+"_exposed"]
        assert trial["counters"] == metric["counters"] == int(trial["success"]), trial
        if trial["success"] or trial["species"] != "sarcophagus":
            assert trial["exposed"] == int(not trial["success"]), trial
    assert "Received passengers" not in log(cd/"console.log")
    (work/"tests.json").write_text(json.dumps(data, ensure_ascii=False, indent=2), "utf8")
    print("ELITEPLAY PASS", len(data), "trials", sum(t["counters"] for t in data), "counters", flush=True)


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--eula", required=True, type=Path)
    parser.add_argument("--cases", nargs="+", choices=CASES, default=list(CASES))
    parser.add_argument("--modded", action="store_true")
    parser.add_argument("--paired", action="store_true")
    parser.add_argument("--export", action="store_true")
    test(parser.parse_args())
