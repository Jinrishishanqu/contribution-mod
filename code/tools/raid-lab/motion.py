"""Capture real casts in the 26.3 renderer. No fabricated poses, client AI or damage tweaks.

The operator moves the player above the encounter to warm nearby chunks, then to a fixed
viewpoint on the arena floor. The test player has resistance and remains still. This is a
rendering check, not a demonstration of optimal play or an encounter difficulty measurement.
"""
import argparse
import json
import math
import time
from dataclasses import dataclass
from pathlib import Path

import casting
from bestiary import TABLE
from counters import Fight
from duel import BOSS
from lab import check_receipts, client, prepare, server, stage, verify_raid_server, wait

BOSSES = {foe["key"]: (key, i) for key, foes in TABLE.items() for i, foe in enumerate(foes[:3])}
DEFAULT = ["gantry", "iceclaw", "smith", "pollen", "stinger", "angler", "taiko", "palimpsest"]


@dataclass(frozen=True)
class Shot:
    view: tuple[float, float, float] | None = None
    focus_z: float = 0
    phase_two: bool = True
    third_person: bool = False
    range: float = 3.88
    seconds: float = 5.8


# Keep shots with different fields of view in one server/client session.
# Both the player and the camera use coordinates relative to the same spawn.
def showcase(enemy):
    if enemy in ("admiral", "foreman", "pharaoh"):
        return Shot((-2.39, 2.67, -3.06), -.8, phase_two=False, seconds=5.6)
    if enemy == "aurora":
        # The last two blocks of the slide are inside the door.
        return Shot((.58, 2.62, -11.87), -7.5, range=5.65, seconds=5.9)
    if enemy == "solstice":
        return Shot((-4.47, 2.95, -4.68), -4.45, range=5.65, seconds=5.9)
    if enemy == "smith":
        return Shot((2.04, 2.42, -3.56), third_person=True, seconds=5.9)
    if enemy in ("crucible", "bellows"):
        return Shot((3.12, 2.6, -3.4), third_person=True)
    if enemy in ("regent", "angler", "turtle"):
        return Shot((2.55, 2.42, -2.7), seconds=5.6)
    if enemy in ("gantry", "dynamo"):
        return Shot((2.55, 2.21, -3.5))
    if enemy in ("stinger", "taiko", "palimpsest", "astrolabe"):
        return Shot((-2.12, 2.25, -3.68))
    if enemy in ("warden", "archivist", "pollen", "watchman"):
        return Shot(phase_two=False, seconds=5.6)
    return Shot()


def clip(fight, enemy, args, size, modded):
    c = fight.c
    field = fight.key
    fight.send("time set 3000")
    fight.send("effect give RailFox minecraft:resistance 120 4 true")
    fight.select(6)
    # Remain outside acquisition range until the client has loaded the arena.
    x, z = fight.x, fight.z
    # Keep the warm-up pad below FLOOR + HEIGHT (99) and outside 17-block aggro.
    pad = f"{int(x)} 96 {int((z-21) // 1)}"
    fight.send("setblock " + pad + " minecraft:barrier")
    fight.send(f"tp RailFox {x} 97 {z-21} 0 35")
    c.at(x, 97, z-21, tolerance=.5, timeout=14)
    c.until(lambda s: s.endswith("true"), "window", 7)
    c.input("hud off")
    time.sleep(5.0)
    fight.send(f"tp {BOSS} {x} 81 {z} 180 0")
    if args.phase_two:
        fight.send(f"damage {BOSS} 35 minecraft:magic")
    c.input("watch-casts " + enemy)
    dz = -args.range
    fight.send(f"tp RailFox {x} 81 {z+dz} 0 7")
    fight.send("setblock " + pad + " minecraft:air")
    c.at(x, 81, z + dz, tolerance=.62, timeout=15)
    c.interval = .006
    if args.view:
        dx, dy, offset = args.view
        forward = args.focus_z - offset
        yaw = math.degrees(math.atan2(dx,forward))
        pitch = math.degrees(math.atan2(dy-1.18, math.hypot(dx,forward)))
        if args.third_person:
            # Vanilla third person backs the camera away by four blocks (or
            # until it hits a wall). Put its anchor that much farther forward.
            # This shows fire on the actor instead of across the entire screen.
            ratio = 4.0 / math.hypot(dx, dy-1.18, forward)
            dx -= dx * ratio
            dy -= (dy-1.18) * ratio
            offset += forward * ratio
            c.input("perspective THIRD_PERSON_BACK")
        assert c.input(f"fixed-view {x+dx} {81+dy} {z+offset} {yaw} {pitch}")=="fixed"
    def ready(text):
        for line in text.splitlines():
            if f" {enemy}_0" in line and "hidden=true" in line and "pick=" in line:
                hp = float(line.split("pick=")[1].split()[1])
                maximum = float(line.split(" max=")[1].split()[0])
                # Check the replicated phase, not just the setup command.
                if 0 < hp <= maximum and (2 * hp <= maximum) == args.phase_two:
                    return hp
        return None

    rigs = c.until(ready, "rigs", 14)
    start_hp = ready(rigs)
    c.until(lambda s: " · 蓄力" in s, "casts", 15)
    c.input(f"film {enemy} {round(1000 * args.seconds)}")
    time.sleep(args.seconds)
    take = c.until(lambda s: s != "pending", "take", 12)
    frames = [[name, int(ms)] for name, ms in (s.split() for s in take.splitlines())]
    assert len(frames) >= 10
    print("CAPTURE GAP", enemy, max(b[1]-a[1] for a,b in zip(frames,frames[1:])), flush=True)
    trace = c.until(lambda s: " · 破绽" in s, "casts", 14).splitlines()
    if args.view:
        assert c.input("fixed-view")=="player"
        if args.third_person:
            c.input("perspective FIRST_PERSON")
    c.input("hud on")
    c.interval = .06
    c.input("stop-casts")
    fight.send(f"damage {BOSS} 200 minecraft:player_attack by RailFox")
    c.until(lambda s: f" {enemy}_0" not in s, "rigs", 14)
    c.interval = .2
    # Saving is offline PNG encoding. Do not give the combat assertions
    # extra time just because a full-resolution take is slow to flush.
    c.until(lambda s: s == "complete", "saved", 180)
    paths = [c.cd / "screenshots" / (name + ".png") for name, _ in frames]
    wait(lambda: all(p.is_file() and p.stat().st_size > 1024 for p in paths), 32, "all PNG files")
    print("CLIP", field, enemy, trace, len(frames), frames[-1][1], "ms", flush=True)
    return dict(theme=field, enemy=enemy, trace=trace, frames=frames, size=size,
                phaseTwo=args.phase_two, modded=modded, startHP=start_hp, fixed=bool(args.view),
                thirdPerson=args.third_person, view=args.view, focusZ=args.focus_z, distance=args.range)


def test(args):
    work, runtime, probe = prepare("motion-")
    sd, cd = stage(work, runtime, probe, args.eula, modded=args.modded, window="1440x900@3")
    # Profile this temporary recording JVM only. The server and player
    # installations keep their normal options.
    from lab import ENC
    run = cd / "run.args"
    vm = run.read_text(encoding=ENC).replace("-Xms256M", "-Xms1024M").replace("-Xmx1408M", "-Xmx2304M")
    run.write_text("-Xlog:gc,safepoint:file=film-pauses.log:timemillis,uptime,level,tags\n" + vm,
                   encoding=ENC)
    casting.install(sd, runtime)
    records = []
    with server(sd) as back, client(cd) as c:
        fight = Fight(back, c)
        fight.start()
        size = c.maximize()
        for key in args.bosses:
            field, idx = BOSSES[key]
            casting.choose(sd, idx)
            fight.deploy_on(field, args.modded)
            try:
                shot = showcase(key) if args.showcase else args
                records.append(clip(fight, key, shot, size, args.modded))
            except (TimeoutError, AssertionError):
                report = {q: c.input(q) for q in ("cast-log", "casts", "rigs", "scene", "status")}
                (work/"failed.json").write_text(json.dumps(report,ensure_ascii=False,indent=2),"utf8")
                raise
            (work/"motion.json").write_text(json.dumps(records, ensure_ascii=False, indent=2), "utf8")
            fight.finish()
    verify_raid_server(sd)
    contacts = []
    check_receipts(sd, ["EXTRACTED"] * len(records), contacts=contacts)
    for record, contact in zip(records, contacts, strict=True):
        assert contact["boss"] == record["enemy"] and contact["boss_near"] and contact["boss_down"]
        assert contact["boss_targets"] > 0
        assert len(record["frames"]) >= 10, record["enemy"]
    print("MOTION PASS", len(records), sum(len(r["frames"]) for r in records), "frames", flush=True)


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--eula", required=True, type=Path)
    parser.add_argument("--bosses", nargs="+", choices=BOSSES, default=DEFAULT)
    parser.add_argument("--modded", action="store_true")
    parser.add_argument("--phase-two", action="store_true")
    parser.add_argument("--showcase", action="store_true",
                        help="Choose phase, camera and duration per boss instead of manual settings")
    parser.add_argument("--view", type=float, nargs=3, metavar=("X", "Y", "Z"),
                        help="Use a client-only fixed camera offset from the starting boss position")
    parser.add_argument("--third-person", action="store_true", help="Use vanilla third person with --view")
    parser.add_argument("--focus-z", type=float, default=0, help="Aim along the charge path")
    parser.add_argument("--range", type=float, default=3.88)
    parser.add_argument("--seconds", type=float, default=4.55)
    args = parser.parse_args()
    if len(set(args.bosses)) != len(args.bosses) or not (2 < args.range < 8 and 1 < args.seconds < 12):
        parser.error("Use distinct bosses, a 2–8 block viewing distance and a 1–12 second clip")
    if args.view and not all(math.isfinite(n) and abs(n) <= 12 for n in [*args.view, args.focus_z]):
        parser.error("Use an offset within 12 blocks of the demonstration")
    if args.third_person and (not args.view or math.hypot(args.view[0],args.view[1]-1.18,
                                                         args.view[2]-args.focus_z)<4):
        parser.error("A third person camera needs a --view distance of at least four blocks")
    test(args)
