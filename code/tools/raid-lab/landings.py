"""Independent assertions in arena-local coordinates for the first test slot (520, 80, 8)."""

DROPS = {
    "depot": ((-108, 110), (110, -108), (-104, -106), (110, 106), (-116, -34), (112, 12)),
    "frost": ((154, 103), (-148, -96), (-150, 103), (148, -103), (-158, 10), (161, -12)),
    "forge": ((-103, 142), (104, -143), (-109, -134), (105, 135), (-114, 32), (111, -21)),
    "grove": ((124, 140), (-118, -137), (135, -133), (-132, 132), (-142, 18), (143, -12)),
    "dune": ((147, -146), (-148, 145), (-144, -145), (145, 143), (-154, 44), (158, -12)),
    "reef": ((-126, -14), (127, 14), (-118, -121), (117, 121), (-119, 120), (121, -116)),
    "bloom": ((-139, -106), (141, 107), (139, -106), (-137, 106), (-143, 9), (145, -12)),
    "archive": ((99, 123), (-106, -121), (111, -117), (-104, 121), (-115, 14), (114, -9)),
}
FREE_GATE = dict(
    depot=(30, 119),
    frost=(31, -118),
    forge=(115, 71),
    grove=(-149, -96),
    dune=(-164, -46),
    reef=(0, 23),
    bloom=(149, 56),
    archive=(-55, -129),
)
CENTER = dict(
    depot=(0, -32),
    frost=(-24, 0),
    forge=(0, -64),
    grove=(0, 0),
    dune=(0, 56),
    reef=(0, 0),
    bloom=(20, 0),
    archive=(0, 0),
)
CORE = dict(CENTER, frost=(-41, -9), forge=(32, -89))


def approach(row):
    x, _, z = map(float, row.split()[2:5])
    return round(x - 520.5), round(z - 8.5)


def landing_cache(row, transport=False):
    x, z = approach(row)
    return cache_at(x, z, transport)


def cache_at(x, z, transport=False):
    key = next(name for name, points in DROPS.items() if (x, z) in points)
    variant = DROPS[key].index((x, z)) % 3 - 1
    a, b, c, d = {
        "depot": (11, 9, 18, 15),
        "frost": (5, 12, 18, 11),
        "forge": (9, 6, 9, 18),
        "grove": (9, 9, 18, 18),
        "dune": (7, 10, 19, 9),
        "reef": (12, 6, 7, 18),
        "bloom": (6, 8, 17, 13),
        "archive": (8, 10, 19, 10),
    }[key]
    dx, dz = (c, d - variant) if transport else (a + variant, b)
    return 520 + x + (dx if x < 0 else -dx), 8 + z + (dz if z < 0 else -dz)


def arrival(c, key, timeout=165, compass=True):
    def here(row):
        if not row.startswith("- ") or len(row.split()) < 6:
            return False
        x, y, z = map(float, row.split()[2:5])
        return abs(y - 81) <= 0.51 and any(
            abs(x - 520.5 - a) < 0.51 and abs(z - 8.5 - b) < 0.51 for a, b in DROPS[key]
        )

    start = c.until(here, "status", timeout)
    if compass:
        x, z = FREE_GATE[key]
        c.until(lambda v: v == f"{520 + x} {8 + z}", "compass", 15)
    return start
