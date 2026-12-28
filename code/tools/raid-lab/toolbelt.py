"""Move a real supply from a barrel to the quick slot and use it in the same expedition."""

import argparse
import re
import time
from pathlib import Path

from lab import ROOT, client, command, log, prepare, server, stage, check_receipts
from landings import DROPS
from search import close, opened, settle, slots
from workshop import Trial


def sites():
    for x, z in DROPS["depot"]:
        for dx, dz in ((15, 16), (11, 9)):
            yield 520 + x + (dx if x < 0 else -dx), 8 + z + (dz if z < 0 else -dz)
    for x, z in ((-92, 12), (-84, 20), (84, -68), (92, -60)):
        yield 520 + x, 8 + z
    for x, z in (
        (-34, -57),
        (-28, -67),
        (-38, -64),
        (3, -57),
        (-3, -67),
        (7, -64),
        (34, -57),
        (28, -67),
        (38, -64),
        (-28, 3),
        (-34, -7),
        (-24, -4),
        (3, 3),
        (-3, -7),
        (7, -4),
        (34, 3),
        (28, -7),
        (38, -4),
    ):
        yield 520 + x, 8 + z


def test(eula):
    work, runtime, probe = prepare("belt-")
    sd, cd = stage(work, runtime, probe, eula)
    items = log(ROOT / "code/src/main/java/cn/contribution/raid/Goods.java")
    tools = {
        title
        for key, title in re.findall(r'([A-Z]+)\(\s*"([^"]+)",\s*"[a-z_]+",\s*Type.TOOL', items)
        if key
        not in {
            "CUTTER",
            "SCREEN",
            "UPDRAFT",
            "BIVOUAC",
            "BORER",
            "SWITCH",
            "STILL",
            "ZEPHYR",
            "PARRY",
            "PROSPECT",
            "MIRROR",
            "BANDAGE",
            "BEACON",
        }
    }
    assert len(tools) >= 18, tools
    with server(sd) as back, client(cd) as c:
        trial = Trial(back, c)
        c.at(8.5, 81, 12.5, timeout=260)
        c.until(lambda t: t.startswith("- ") and len(t.split()) >= 7)
        time.sleep(4)
        c.maximize()

        def borrow(tool):
            c.input("command raid")
            c.visible("行动携行袋", 15)
            trial.pick(tool, "取用或丢弃")
            trial.pick("临时装备")
            c.until(lambda v: v.startswith("- ") and v.split()[6] == "5", "status", 10)
            current = slots(c)
            assert current[41] == (1, tool) and 10 not in current, current

        # Never seed or inject the loot. Another field can be rolled if we only found equipment.
        for attempt in range(3):
            trial.deploy()
            command(back, "effect give RailFox minecraft:resistance 180 4 true")
            for x, z in sites():
                trial.tp(x, z, 82)
                c.until(lambda s: "barrel" in s, f"peek {x} 81 {z}", 10)
                c.input(f"block {x} 81 {z}")
                opened(c)
                time.sleep(0.95)
                choice = next(
                    (
                        (slot, title)
                        for slot, (_, title) in slots(c).items()
                        if slot < 27 and title in tools
                    ),
                    None,
                )
                if not choice:
                    close(c)
                    continue
                slot, tool = choice
                after = settle(c, slot, "QUICK_MOVE")
                assert after.get(28) == (1, tool) and slot not in after, after
                close(c)
                print("FOUND", x, z, slot, tool, flush=True)
                borrow(tool)
                trial.select(0)
                c.input(f"block {x} 81 {z}")
                c.visible("搜寻 · ", 15)
                time.sleep(0.8)
                restored = slots(c)
                assert (
                    restored[28] == (1, tool) and 59 not in restored and slot not in restored
                ), restored
                close(c)
                borrow(tool)
                c.picture("borrowed")
                c.input("use")
                c.until(lambda v: tool not in v, "read", 8)
                c.input("command raid")
                c.visible("行动携行袋", 15)
                c.until(lambda v: "携行袋为空" in v, "read", 10)
                close(c)
                trial.extract()
                c.input("close")
                print("USED", tool, flush=True)
                break
            else:
                trial.extract()
                close(c)
                continue
            break
        else:
            raise AssertionError("No disposable supply in three successive sweeps")
    rows = check_receipts(sd, ["EXTRACTED"] * (attempt + 1))
    assert all(not row["carried"] and not row["cargo_value"] for row in rows)
    print(
        "BELT PASS: temporary equip, stow, borrow again, spend, no warehouse duplicate", flush=True
    )


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--eula", required=True, type=Path)
    test(parser.parse_args().eula)
