"""One real multiplayer draw, two UI paths, delayed tracking and different exit times.

Unsafe to run against a live server. Uses only the temporary server and two QA clients.
"""
import argparse
import re
from pathlib import Path

from bestiary import TABLE
from duel import BOSS
from lab import check_receipts, command, log, verify_raid_server
from landings import FREE_GATE
from party import tandem
from rivals import deploy


def carrier(c, bosses, want=None):
    def find(lines):
        for line in lines.splitlines():
            match = re.search(r" ([a-z0-9_]+)_0\b", line)
            if match:
                enemy = match.group(1)
                if enemy not in bosses or want and enemy != want:
                    continue
                bones = bosses[enemy]
                if f"hidden=true parts={bones} " in line and all(f" {enemy}_{i}" in line for i in range(bones)):
                    return enemy
        return None
    reply = c.until(find, "rigs", 16)
    enemy = find(reply)
    assert reply.count(f" {enemy}_0") == 1, reply
    return enemy


def test(eula, theme):
    bosses = {entry["key"]: len(entry["bones"]) for entry in TABLE[theme][:3]}
    with tandem(eula, "observers-") as (sd, cd, guest_cd, back, host, guest):
        deploy(host, guest, theme)
        command(back, "effect give @a minecraft:resistance 190 4 true")
        at = f"execute at {BOSS} run "
        # Keep a common open stage even if a seed puts the west or east approach behind a wall.
        command(back, at+"fill ~-9 ~2 ~-9 ~9 ~2 ~9 minecraft:smooth_stone")
        command(back, at+"fill ~-9 ~3 ~-9 ~9 ~11 ~9 minecraft:air")
        command(back, at+f"tp {BOSS} ~ ~3 ~ 180 0")
        host.interval = guest.interval = .08
        command(back, at+"tp RailFox ~ ~ ~-3.8 0 9")
        boss = carrier(host, bosses)
        host.input("watch-casts "+boss)
        host.until(lambda s: " · 蓄力" in s, "casts", 17)
        command(back, at+"tp DockCat ~3.8 ~ ~ 90 9")
        assert carrier(guest, bosses, boss) == carrier(host, bosses, boss)
        guest.input("watch-casts "+boss)
        guest.until(lambda s: " · 破绽" in s, "casts", 19)
        host.picture("first-viewer")
        guest.picture("second-viewer")
        u, v = FREE_GATE[theme]

        def leave(c, player):
            command(back, f"tp {player} {520+u+.5} 81 {8+v+.5}")
            c.visible("已撤离", 50)
            c.input("close")
            c.until(lambda s: "_0" not in s, "rigs", 15)
            c.until(lambda s: "beast_" not in s, "scene", 15)

        leave(host, "RailFox")
        assert carrier(guest, bosses, boss) == boss
        command(back, "damage "+BOSS+" 200 minecraft:player_attack by DockCat")
        guest.until(lambda s: boss+"_0" not in s, "rigs", 9)
        guest.until(lambda s: "beast_"+boss not in s, "scene", 9)
        leave(guest, "DockCat")
    verify_raid_server(sd)
    contacts = []
    outcomes = check_receipts(sd, ["EXTRACTED"] * 2, contacts=contacts)
    assert len({e["player"] for e in contacts}) == 2 and sum(e["first_bonus"] for e in outcomes) == 320
    assert all(e["party"] == 2 and e["boss"] == boss and e["boss_near"] for e in contacts)
    assert [e["boss_down"] for e in contacts] == [False, True], contacts
    for folder in [cd, guest_cd]:
        warnings = [l for l in log(folder/"console.log").splitlines() if "Received passengers" in l]
        assert not warnings, warnings[:5]
    print("OBSERVERS PASS", boss, bosses[boss], "joints, two clients, first exit alive, second defeated",
          [e["boss_targets"] for e in contacts], flush=True)


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--eula", required=True, type=Path)
    parser.add_argument("--map", choices=TABLE, default="depot")
    args = parser.parse_args()
    test(args.eula, args.map)
