package cn.contribution.raid.world;

import java.util.Random;

/** Occupied plots have a clear centre, two loot alcoves and at least two escape directions. */
final class FieldBuildings extends MapBrush {
    FieldBuildings(RaidLayout map, Random rng) {
        super(map, rng);
    }

    void build(int x, int z, String name, int index) {
        l.outpost(x, z, name);
        int s = rng.nextBoolean() ? 1 : -1;
        int v = Math.floorMod(index + (int) l.seed(), 3);
        switch (theme) {
            case DEPOT -> {
                shed(x, z, s);
                // Pick the loose crate at the open end or cross between the pallets.
                cache(x + s * (2 + v), z - 6 * s, 0, name + "进货口");
                box(x - s * 3, 1, z - 2 * s, x - s * 3, 3, z + 2 * s, "waxed_cut_copper");
                box(x - s * 4, 1, z - 2 * s, x - s * 4, 1, z + 2 * s, "smooth_stone_slab");
                survey(x - 5 * s, 1, z + (v - 1) * 3, name);
            }
            case FROST -> {
                lodge(x, z, s);
                // The leeward bin is outside, the other behind the stove.
                box(x - 4, 0, z + 7 * s, x + 4, 0, z + 9 * s, WOOD);
                cache(x + s * (2 + v), z + 8 * s, 0, name + "栈桥");
                box(x - 2 * s, 1, z - 2, x - 2 * s, 3, z + 1, BEAM);
                survey(x - 4 * s, 1, z + v, name);
            }
            case FORGE -> {
                furnace(x, z, index);
                cache(x + 2 * s, z + 5, 0, name + "炉脚");
                // The linked cooling pipe runs under a grated inspection floor.
                for (int i = -5; i <= 5; i++) {
                    int h = Math.min(5, i + 6);
                    for (int k = 0; k <= 1; k++)
                        at(x + i * s, h, z - (2 + k), "waxed_copper_grate");
                }
                box(x + s, 5, z - 3, x + 4 * s, 5, z + 1, "waxed_copper_grate");
                survey(x + (2 + v) * s, 6, z + 1, name);
            }
            case GROVE -> {
                bower(x, z, s);
                cache(x + s * (2 + v), z + 4, 0, name + "树根");
                survey(x - s * (2 + v), 6, z + 2 * s, name);
            }
            case DUNE -> {
                mastaba(x, z, s);
                cache(x - s * 2, z - 6 * s, 0, name + "供桌");
                // An offset dogleg on the inside. A white lintel marks the open end.
                box(x - 3, 1, z + 2 * s, x + 2, 4, z + 2 * s, "cut_sandstone");
                box(x - 3, 1, z + 2 * s, x - 3, 4, z + 5 * s, "red_sandstone");
                at(x + 2, 3, z + 2 * s, WARM);
                survey(x + 1 - v, 1, z + (4 + v) * s, name);
            }
            case REEF -> {
                pavilion(x, z, s);
                cache(x + 6 * s, z + (v - 1) * 2, 0, name + "外庭");
                // Two breaks in an inner crescent. Walk the glass lip or traverse the court.
                for (int k = -3; k <= 3; k++) {
                    if (k != s * 2) column(x - s * 2, z + k, 3, "dark_prismarine");
                    at(x - s * 3, 0, z + k, "cyan_stained_glass");
                    at(x + k, 0, z - 3 * s, "cyan_stained_glass");
                }
                survey(x - 4 * s, 1, z + (v - 1) * 2, name);
            }
            case BLOOM -> {
                shop(x, z, s);
                cache(x - 3 * s, z + 2 * s, 0, name + "铺面");
                survey(x + (v - 1) * 4, 6, z + 8 * s, name);
            }
            case ARCHIVE -> {
                dome(x, z, index);
                cache(x + 3 * s, z + 4 * s, 0, name + "借阅");
                for (int i : SIDES) {
                    box(x + i * 2, 1, z - 3 * i, x + i * 2, 4, z + i, "bookshelf");
                    at(x + i * 2, 4, z + i, LIGHT);
                    box(x + i * 3, 0, z - 3 * i, x + i * 3, 0, z + 3 * i, "smooth_quartz");
                }
                survey(x - (4 + v % 2) * s, 1, z + (v - 1) * 3, name);
            }
        }
    }

    private void survey(int x, int h, int z, String name) {
        cache(x, h, z, 1, name + (h == 1 ? "藏匣" : "上层藏匣"), RaidLayout.CacheRole.SURVEY);
    }

    private void shed(int x, int z, int side) {
        String frame = "polished_deepslate";
        for (int i : SIDES) {
            int a = x + 7 * i;
            for (int t = -8; t <= 8; t++) {
                if (Math.abs(t) > 2) box(a, 1, z + t, a, 5, z + t, t % 4 == 0 ? frame : theme.wall);
                at(a, 6, z + t, theme.paint);
                if (t % 4 == 0) {
                    box(a, 7, z + t, x, 7, z + t, frame);
                    at(a, 5, z + t, LIGHT);
                }
            }
            box(x + 3 * i, 1, z + 6 * side, x + 5 * i, 3, z + 7 * side, "waxed_cut_copper");
            box(x + 2 * i, 0, z - 8, x + 2 * i, 0, z + 8, "yellow_concrete");
        }
        for (int i = -7; i <= 7; i++) {
            int y = 7 + (7 - Math.abs(i)) / 3;
            box(
                    x + i,
                    y,
                    z - 8,
                    x + i,
                    y,
                    z + 8,
                    Math.abs(i) <= 1 ? "glass" : "smooth_stone_slab@top");
        }
    }

    private void lodge(int x, int z, int s) {
        for (int i : SIDES) {
            for (int k : SIDES) {
                column(x + i * 6, z + k * 6, 6, BEAM);
                box(x + i * 6, 1, z + k * 5, x + i * 6, 4, z + k * 2, WOOD);
                box(x + i * 6, 3, z + k * 4, x + i * 6, 3, z + k * 2, "light_blue_stained_glass");
                box(x + i * 5, 1, z + k * 6, x + i * 2, 4, z + k * 6, WOOD);
            }
            box(x + i * 6, 5, z - 6, x + i * 6, 5, z + 6, BEAM);
            box(x - 6, 5, z + i * 6, x + 6, 5, z + i * 6, BEAM);
            at(x + 3 * i, 4, z + 6 * s, "lantern@hanging");
            box(x + 4 * i, 1, z + 4 * s, x + 5 * i, 1, z + 4 * s, "spruce_slab");
        }
        for (int i = -8; i <= 8; i++) {
            int h = 5 + (8 - Math.abs(i)) / 2;
            box(x + i, h, z - 8, x + i, h, z + 8, "snow_block");
            for (int k : SIDES) if (h >= 6) box(x + i, 6, z + 6 * k, x + i, h - 1, z + 6 * k, WOOD);
        }
        column(x + 4 * s, z - 4, 11, "stone_bricks");
        at(x + 4 * s, 11, z - 4, "smooth_stone_slab");
        at(x + 4 * s, 1, z - 3, WARM);
    }

    private void furnace(int x, int z, int index) {
        int roof = 11 + index % 4;
        for (int i = -8; i <= 8; i++)
            for (int k = -8; k <= 8; k++) {
                int d = i * i + k * k;
                if (d >= 43 && d <= 58) {
                    if (Math.min(Math.abs(i), Math.abs(k)) > 1)
                        box(x + i, 1, z + k, x + i, 5, z + k, theme.wall);
                    box(x + i, 6, z + k, x + i, 10, z + k, "polished_basalt");
                    at(x + i, 6, z + k, "waxed_exposed_copper");
                    at(x + i, 9, z + k, (i + k) % 4 == 0 ? WARM : theme.paint);
                }
                if (d >= 11 && d <= 20) box(x + i, 11, z + k, x + i, roof, z + k, theme.wall);
            }
        for (int s : SIDES)
            for (int k : SIDES) {
                int a = x + s * 4, b = z + k * 4;
                column(a, b, 10, "polished_blackstone_bricks");
                at(a, 3, b, "glowstone");
                box(a, 10, b, x, 10, b, "waxed_cut_copper");
            }
    }

    private void bower(int x, int z, int s) {
        for (int i : SIDES)
            for (int k : SIDES) {
                int a = x + 5 * i, b = z + 5 * k;
                box(a, 1, b, a + i, 13, b + k, "jungle_log");
                for (int h = 0; h <= 3; h++)
                    disk(
                            a,
                            12 + h,
                            b,
                            4 - Math.max(0, h - 1),
                            h == 2 ? "flowering_azalea_leaves" : "jungle_leaves");
                box(a, 1, b, a - 3 * i, 1, b, "moss_block");
                box(a, 6, b, x, 6, b, "jungle_planks");
                box(a, 6, b, a, 6, z, "jungle_planks");
                at(a, 5, b - k, WARM);
            }
        // At a connected end the deck continues across the plot boundary. Unlinked
        // ends descend to the ground, so the canopy is traversable in both directions.
        box(x - 4, 5, z - 4, x + 4, 5, z + 4, "jungle_planks");
        for (int dx : new int[] {0, 1}) {
            for (int dir : SIDES) {
                int a = dx * dir, b = (1 - dx) * dir;
                boolean linked = false;
                for (var road : l.streets()) {
                    var first = road.from();
                    var last = road.to();
                    int toward =
                            first.x() == x && first.z() == z
                                    ? 1
                                    : last.x() == x && last.z() == z ? -1 : 0;
                    if (toward * ((last.x() - first.x()) * a + (last.z() - first.z()) * b) > 0)
                        linked = true;
                }
                for (int i = 5; i <= 10; i++) {
                    int h = linked ? 5 : Math.min(5, 11 - i);
                    for (int k = -1; k <= 1; k++) {
                        at(
                                x + i * a + k * b,
                                h,
                                z + i * b + k * a,
                                k == 0 && i == 5 ? LIGHT : "jungle_planks");
                        if (i == 5) at(x + i * a + k * b, h + 1, z + i * b + k * a, null);
                    }
                }
            }
        }
    }

    private void mastaba(int x, int z, int s) {
        for (int h = 1; h <= 10; h++) {
            int d = 10 - h;
            String stone = h == 3 || h == 8 ? "red_sandstone" : h == 10 ? GOLD : "cut_sandstone";
            for (int i : SIDES)
                for (int k = -d; k <= d; k++) {
                    if (h < 5 && Math.abs(k) <= 1) continue;
                    at(x + i * d, h, z + k, stone);
                    at(x + k, h, z + i * d, stone);
                    if (h < 5 && Math.abs(k) < d) {
                        at(x + i * d, h + 1, z + k, "smooth_sandstone");
                        at(x + k, h + 1, z + i * d, "smooth_sandstone");
                    }
                }
        }
        for (int i : SIDES)
            for (int k : SIDES) {
                column(x + 4 * i, z + 4 * k, 6, "chiseled_sandstone");
                at(x + 4 * i, 2, z + 4 * k, WARM);
                if (k == s)
                    box(x + 2 * i, 1, z + 5 * k, x + 3 * i, 1, z + 5 * k, "smooth_sandstone_slab");
            }
        at(x, 9, z, WARM);
    }

    private void pavilion(int x, int z, int s) {
        for (int i : SIDES)
            for (int k : SIDES) {
                column(x + i * 6, z + k * 4, 9, "prismarine_bricks");
                column(x + i * 4, z + k * 6, 9, "prismarine_bricks");
                box(x + i * 6, 9, z + k * 4, x + i * 4, 9, z + k * 6, "dark_prismarine");
                at(x + i * 6, 4, z + k * 4, LIGHT);
                if (i == s)
                    box(x + 5 * i, 1, z + k * 4, x + 5 * i, 2, z + k * 5, "pink_terracotta");
            }
        for (int t = -6; t <= 6; t++) {
            int h = 10 + (6 - Math.abs(t)) / 2;
            for (int i : SIDES) {
                at(x + t, h, z + i * 4, "prismarine_bricks");
                at(x + i * 4, h, z + t, "prismarine_bricks");
                at(x + t, 0, z + i * 7, "cyan_stained_glass");
            }
        }
        disk(x, 11, z, 3, "cyan_stained_glass");
        disk(x, 12, z, 2, LIGHT);
        at(x, 13, z, GOLD);
    }

    private void shop(int x, int z, int s) {
        String frame = "dark_oak_log";
        for (int i : SIDES) {
            for (int k : SIDES) {
                int a = x + 6 * i, b = z + 5 * k;
                column(a, b, 6, frame);
                box(a, 1, b - k, a, 4, b - 3 * k, "white_terracotta");
                box(a, 3, b - k, a, 3, b - 3 * k, "cherry_planks");
                box(a - i, 1, b, a - 4 * i, k == s ? 4 : 1, b, "stripped_cherry_log");
                at(a - i, 4, b + k, "lantern@hanging");
            }
            box(x - 6, 5, z + i * 5, x + 6, 5, z + i * 5, frame);
            box(x + i * 6, 5, z - 5, x + i * 6, 5, z + 5, frame);
            box(x + i * 4, 1, z + 3 * s, x + i * 5, 1, z + 3 * s, "dark_oak_slab");
            for (int k = 0; k <= 6; k++) {
                int h = 11 - k;
                box(
                        x - 8,
                        h,
                        z + k * i,
                        x + 8,
                        h,
                        z + k * i,
                        "deepslate_tile_stairs@" + (i < 0 ? "south" : "north"));
                for (int a : SIDES) at(x + 8 * a, h + 1, z + k * i, "deepslate_tile_slab");
                if (k < 5)
                    for (int a : SIDES)
                        box(
                                x + 6 * a,
                                6,
                                z + k * i,
                                x + 6 * a,
                                h - 1,
                                z + k * i,
                                "white_terracotta");
            }
        }
        box(x - 8, 12, z, x + 8, 12, z, "polished_blackstone_slab");
        for (int i = -4; i <= 4; i++)
            at(x + i, 5, z - 6 * s, i % 2 == 0 ? "red_wool" : "white_wool");
        // Upper galleries join the adjacent shops. Both sides can climb from the alley.
        for (int k : SIDES) {
            box(x - 10, 5, z + 7 * k, x + 10, 5, z + 8 * k, "cherry_planks");
            for (int i : SIDES) {
                column(x + 6 * i, z + 7 * k, 4, "dark_oak_log");
                box(x + 9 * i, 5, z + 5 * k, x + 10 * i, 5, z + 7 * k, "cherry_planks");
                at(x + 10 * i, 5, z + 4 * k, "cherry_planks");
                for (int h = 1; h <= 5; h++) at(x + 9 * i, h, z + k * h, "dark_oak_planks");
            }
        }
    }

    private void dome(int x, int z, int index) {
        for (int i : SIDES)
            for (int k : SIDES) {
                int a = x + 6 * i, b = z + 6 * k;
                column(a, b, 8, "polished_tuff");
                box(a - i, 1, b, a - 4 * i, 4, b, "bookshelf");
                box(a, 1, b - k, a, 4, b - 4 * k, "bookshelf");
                box(a, 7, b, x, 7, b, "dark_oak_planks");
                box(a, 7, b, a, 7, z, "dark_oak_planks");
                at(a - i, 6, b, "lantern@hanging");
            }
        for (int y = 0; y < 7; y++) {
            int r = 53 - y * y;
            for (int a = -7; a <= 7; a++)
                for (int b = -7; b <= 7; b++) {
                    int d = a * a + b * b;
                    if (d > r - 15 && d <= r)
                        at(
                                x + a,
                                8 + y,
                                z + b,
                                (a == 0 || b == 0)
                                        ? "waxed_cut_copper"
                                        : index % 2 == 0
                                                ? "purple_stained_glass"
                                                : "blue_stained_glass");
                }
        }
        disk(x, 14, z, 2, "waxed_cut_copper");
        at(x, 15, z, "pearlescent_froglight");
    }
}
