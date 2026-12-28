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
        // The two opposite storage positions also keep the patrol's line of sight through the room.
        switch (theme) {
            case DEPOT -> shed(x, z, s);
            case FROST -> lodge(x, z, s);
            case FORGE -> furnace(x, z, index);
            case GROVE -> bower(x, z, s);
            case DUNE -> mastaba(x, z, s);
            case REEF -> pavilion(x, z, s);
            case BLOOM -> shop(x, z, s);
            case ARCHIVE -> dome(x, z, index);
        }
        cache(x + 3 * s, z + 2, 0, name + "物资");
        cache(x - 3 * s, z - 2, 1, name + "藏匣", RaidLayout.CacheRole.SURVEY);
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
        bridge(x, z, s > 0, 10, "jungle_planks", s > 0 ? "jungle_fence_ew" : "jungle_fence_ns");
        // Both ground axes stay open. The stairs cross the short axis above the patrol.
        for (int i : SIDES) box(x - 5, 5, z + i * 3, x + 5, 5, z + i * 3, "jungle_planks");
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
        // A climbable goods stair, separate from both open fronts.
        for (int i = 0; i <= 5; i++) at(x + 7 * s, i + 1, z + 5 * s - i * s, "dark_oak_planks");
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
