"""Exercise real menu slots. No server commands, direct inventory writes or model calls."""

import time


def slots(c):
    out = {}
    for row in c.input("read").splitlines():
        pos, qty, label = row.split(" ", 2)
        out[int(pos)] = (int(qty), label)
    return out


def settle(c, slot, kind="PICKUP"):
    c.input(f"slot {slot} {kind}")
    # Allow the server to confirm or reject the vanilla client's speculative click.
    time.sleep(0.43)
    return slots(c)


def opened(c):
    c.visible("搜寻 · ", 16)
    c.until(lambda v: any(r.startswith("10 1 ") for r in v.splitlines()), "read", 12)
    time.sleep(0.6)
    return slots(c)


def close(c):
    c.input("close")
    c.until(lambda s: s.startswith("- "), "status", 12)
    time.sleep(0.25)


def quick(c):
    now = opened(c)
    first = now[10]
    old = [s for s in now if 28 <= s < 54]
    dest = next(i for i in range(28, 54) if i not in old)
    after = settle(c, 10, "QUICK_MOVE")
    # A legitimate boss knockback can close the container between server
    # acceptance and the read. In that case only the inventory slots remain.
    if 54 in after:
        assert after.get(dest) == first and 10 not in after, (now, after)
        close(c)
    else:
        assert (
            36 in after and after.get(dest - 18) == first and c.input("status").startswith("- ")
        ), (now, after)
        print("OUT OF REACH AFTER PICKUP", first, flush=True)
    assert c.input("cursor") == "-"
    # Player inventoryMenu indices are inventory indices for the 27 main cells.
    assert slots(c).get(dest - 18) == first
    return first[1]


def cycle(c, x, z):
    target = f"block {x} 81 {z}"
    c.input(target)
    initial = opened(c)
    c.until(lambda v: any(r.startswith("12 1 ") for r in v.splitlines()), "read", 12)
    time.sleep(1.25)
    initial = slots(c)
    first = initial[10]
    spare = initial[12]
    assert not any(28 <= slot < 54 for slot in initial)
    c.picture("open-barrel")
    # Dropping items, moving kit or swapping hotbar keys may never export anything.
    for slot, kind in [
        (10, "THROW"),
        (10, "SWAP"),
        (54, "QUICK_MOVE"),
        (27, "QUICK_MOVE"),
        (10, "CLONE"),
    ]:
        assert settle(c, slot, kind) == initial, (slot, kind, slots(c), initial)
    assert 10 not in settle(c, 10) and c.input("cursor") == first[1]
    close(c)
    assert c.input("cursor") == "-" and 10 not in slots(c)
    c.input(target)
    assert opened(c) == initial, (slots(c), initial)
    # Manual moves into the far end of the inventory and an occupied-slot exchange.
    settle(c, 10)
    now = settle(c, 53)
    assert now.get(53) == first and 10 not in now and c.input("cursor") == "-"
    settle(c, 12)
    now = settle(c, 53)
    assert now.get(53) == spare and now.get(12) == first and c.input("cursor") == "-"
    now = settle(c, 53, "QUICK_MOVE")
    assert now.get(0) == spare and 53 not in now
    now = settle(c, 12, "QUICK_MOVE")
    assert now.get(28) == first and 12 not in now
    c.picture("taken")
    close(c)
    assert slots(c).get(10) == first
    c.input(target)
    c.visible("搜寻 · ", 12)
    time.sleep(0.6)
    now = slots(c)
    assert 10 not in now and 12 not in now and now.get(0) == spare and now.get(28) == first
    settle(c, 28)
    close(c)
    assert slots(c).get(10) == first
    print("LOOT MOVES PASS", first[1], spare[1], flush=True)
    return first[1]
