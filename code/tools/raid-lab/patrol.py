"""One complete route with normal movement controls, a ray-cast barrel interaction and a walking exit."""

import time


def walk_out(c):
    def walk_to(x, z):
        c.input(f"walk {x} {z}")
        c.until(lambda v: v == "stopped", "movement", 42)
        pos = c.at(x, 81, z, timeout=5, tolerance=0.87)
        print("WALK", pos, flush=True)

    walk_to(479.5, 21.5)
    c.input("aim 476 81 21")
    time.sleep(0.7)
    assert c.input("interact") == "476 81 21"
    c.until(lambda s: "spruce_log" in s, "peek 476 81 21", 12)
    c.until(lambda v: v == "520 57", "compass", 12)
    c.picture("patrol")
    walk_to(479.5, 57.5)
    c.input("look -90 5")
    c.picture("perimeter")
    walk_to(520.5, 57.5)
    print("At gate", c.input("mobs").splitlines()[:3], flush=True)
    start = time.monotonic()
    aid = False
    while time.monotonic() - start < 65:
        state = c.input("status")
        if "阵亡" in state:
            raise AssertionError("Defeated by guards: " + state)
        if "已撤离" in state:
            break
        parts = state.split()
        if abs(float(parts[2]) - 8.5) < 5:
            break
        if not aid and float(parts[5]) <= 12:
            c.input("select 2")
            time.sleep(0.34)
            c.input("use")
            time.sleep(0.34)
            c.input("select 0")
            aid = True
        attack = c.input("strike")
        if attack.startswith("strike "):
            print(attack, flush=True)
        elif abs(float(parts[2]) - 520.5) > 1.15 or abs(float(parts[4]) - 57.5) > 1.15:
            c.input("walk 520.5 57.5")
        time.sleep(0.18)
    c.visible("已撤离", 12)
    c.at(8.5, 81, 12.5, timeout=15)
    c.until(lambda s: "战备到账" in s and "单人再战" in s, "buttons", 12)
    c.picture("evac")
    c.input("close")
    time.sleep(0.8)
    assert c.input("read") == ""
    assert "带回 1 件" in (c.cd / "console.log").read_text(encoding="utf8", errors="replace")
    print("WALK-SEARCH-EXTRACT PASS", flush=True)
