"""Real client movement, ray-cast pickup and evacuation. No teleports or world edits."""

import time
from collections import deque

from search import quick
from landings import approach, landing_cache


def segment(c, target):
    """Re-read actual client blocks; never assume the seed or cross unloaded columns."""
    line, *patch = c.input("floorPatch").strip().splitlines()
    x, z = map(int, line.split())
    width = len(patch)
    radius = width // 2
    assert radius == 43 and len(patch[radius]) == width
    parent = {(x, z): None}
    frontier = deque(parent)
    while frontier:
        a, b = frontier.popleft()
        if (a, b) == target:
            break
        for u, v in ((a + 1, b), (a - 1, b), (a, b + 1), (a, b - 1)):
            if abs(u - x) > radius or abs(v - z) > radius or (u, v) in parent:
                continue
            if patch[radius + v - z][radius + u - x] == ".":
                parent[u, v] = a, b
                frontier.append((u, v))
    if target not in parent:
        return None
    steps = []
    pos = target
    while parent[pos] is not None:
        steps.append(pos)
        pos = parent[pos]
    steps.reverse()
    # Stop at every turn. The probe only rotates the camera and holds forward.
    return [
        point
        for i, point in enumerate(steps)
        if i == len(steps) - 1
        or (steps[i + 1][0] != point[0]) != (point[0] != (steps[i - 1] if i else (x, z))[0])
    ]


def walk_out(c, start):
    def walk_to(x, z):
        c.input(f"walk {x} {z}")
        c.until(lambda v: v == "stopped", "movement", 42)
        pos = c.at(x, 81, z, timeout=5, tolerance=0.87)
        print("WALK", pos, flush=True)

    def walk_patch(x, z):
        until = time.monotonic() + 14
        while (moves := segment(c, (x, z))) is None:
            if time.monotonic() > until:
                raise AssertionError(f"Not reachable in the loaded patch: {x},{z}")
            time.sleep(0.5)
        for a, b in moves:
            walk_to(a + 0.5, b + 0.5)

    a, b = approach(start)
    x, z = landing_cache(start)
    walk_to(x + 0.5, z + 0.5 + (3 if b > 0 else -3))
    c.input(f"aim {x} 81 {z}")
    time.sleep(0.7)
    assert c.input("interact") == f"{x} 81 {z}"
    print("TOOK", quick(c), flush=True)
    c.until(lambda v: v == "550 127", "compass", 12)
    c.picture("patrol")
    # The outer service road is continuous in every depot, even where a train crosses it.
    edge = 520 + (132 if a > 0 else -132)
    walk_patch(edge, z)
    for axis, goal in ((4, 140), (2, 550)):
        for _ in range(10):
            state = c.input("status").split()
            coord = round(float(state[axis]) - 0.5)
            if coord == goal:
                break
            delta = max(-42, min(42, goal - coord))
            if axis == 4:
                walk_to(edge + 0.5, coord + delta + 0.5)
            else:
                walk_to(coord + delta + 0.5, 140.5)
    c.input("look 180 4")
    c.picture("perimeter")
    walk_patch(550, 127)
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
        elif abs(float(parts[2]) - 550.5) > 1.15 or abs(float(parts[4]) - 127.5) > 1.15:
            c.input("walk 550.5 127.5")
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
