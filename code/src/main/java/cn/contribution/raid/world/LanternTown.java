package cn.contribution.raid.world;

import java.util.Random;

/** Staggered shop fronts, passable market stalls and two elevated footways. */
final class LanternTown extends ExpeditionBuilder {
    private static final String RED = "red_concrete",
            POST = "stripped_mangrove_log",
            TILE = "deepslate_tiles",
            TRIM = "dark_oak_planks",
            PANEL = "white_terracotta",
            PINK = "cherry_leaves",
            SCARLET = "red_stained_glass",
            WHITE = "white_concrete";

    LanternTown(RaidLayout l, Random rng) {
        super(l, rng, "当铺", "茶寮", "驿馆", "绢伞铺", "灯纸坊", "戏楼");
    }

    @Override
    String floor(int x, int z) {
        if (Math.abs(x) < 4 || Math.abs(z) < 3)
            return (x + z) % 5 == 0 ? "stone_bricks" : "smooth_stone";
        if (Math.abs(x) == 4 || Math.abs(z) == 3) return TILE;
        if (Math.abs(x) == 18 || Math.abs(z) == 19) return "polished_andesite";
        if (Math.abs(x) >= 40 || Math.abs(z) > 40)
            return Math.floorMod(x + z, 9) == 0 ? "mossy_stone_bricks" : "stone_bricks";
        return rng.nextInt(8) == 0 ? "cobblestone" : theme.ground;
    }

    @Override
    void landscape() {
        core("钟楼", 6, 5);
        roof(0, 0, 6, 10);
        roof(0, 0, 10, 7);
        roof(0, 0, 14, 4);
        for (int h : new int[] {8, 12}) {
            int q = h == 8 ? 5 : 3;
            box(-q, h, -q, q, h + 1, q, PANEL);
            for (int a : SIDES) {
                for (int d = -q; d <= q; d += 2) {
                    at(a * q, h, d, POST);
                    at(d, h, a * q, POST);
                    at(a * q, h + 1, d, WARM);
                    at(d, h + 1, a * q, WARM);
                }
            }
        }
        box(0, 15, 0, 0, 18, 0, TRIM);
        at(0, 18, 0, GOLD);
        box(-7, 5, 0, 7, 5, 0, TRIM);
        box(0, 5, -7, 0, 5, 7, TRIM);
        at(0, 5, 0, GOLD);
        at(0, 4, 0, "lodestone");
        for (int i : SIDES) {
            box(-8, 5, 7 * i, 8, 5, 7 * i, TRIM);
            box(8 * i, 5, -7, 8 * i, 5, 7, TRIM);
            for (int s : SIDES) {
                box(4 * s, 5, i * 4, 4 * s, 5, i * 7, TRIM);
                at(4 * s, 3, 4 * i, "chiseled_deepslate");
                at(6 * s, 4, i * 7, RED);
                at(6 * s, 3, i * 7, "lantern@hanging");
            }
        }
        for (int i : SIDES)
            for (int k : SIDES) {
                column(8 * i, 7 * k, 6, POST);
                column(4 * i, 4 * k, 6, POST);
                at(7 * i, 4, 7 * k, POST);
                at(8 * i, 1, 7 * k, "polished_blackstone_bricks");
                box(8 * i, 5, 7 * k, 9 * i, 5, 7 * k, POST);
                shop(i * (29 + (k == flip ? 1 : -1)), k * (27 + rng.nextInt(4)), k);
                cherry(i * 39, k * 18);
                cherry(i * 22, k * 47);
                cherry(i * 47, k * 32);
                cherry(i * 10, k * 45);
                cherry(i * 8, k * 21);
                stall(23 * i, 14 * k, k);
                stall(34 * i, 14 * k, -k);
            }
        for (int s : SIDES) {
            shop(0, 32 * s, -s);
            int pz = -4 * flip * s;
            int px = 33 * s;
            power(s, px, pz);
            for (int i : SIDES) for (int k : SIDES) column(px + 5 * i, pz + 4 * k, 5, POST);
            roof(px, pz, 5, 6);
            control(s, 22 * s, 5 * s);
            // A level roof run is reached by stairs beyond both ends of the alley.
            int x = 15 * s;
            bridge(x, 0, false, 30, TILE, TRIM);
            loft(x, s * 9);
            for (int k : SIDES) {
                for (int z : new int[] {3, 10, 17, 23}) {
                    int a = x - 2 * s, b = z * k;
                    box(a, 1, b - 1, a, 4, b + 1, PANEL);
                    box(a, 2, b - 1, a, 3, b + 1, SCARLET);
                    at(a, 2, b, WARM);
                    box(a, 5, b - 2, a + s, 5, b + 2, TILE);
                    column(a, b - 2, 5, TRIM);
                }
                box(x + 2 * s, 1, k * 4, x + 2 * s, 4, k * 9, TRIM);
                box(x + 2 * s, 2, k * 5, x + 2 * s, 3, k * 8, PANEL);
            }
            gate(0, s * 42, 5);
            gate(0, s * 18, 6);
            festoon(0, s * 18, true, 6, 6, "dark_oak_slab@top", RED);
            for (int a : SIDES) {
                int z = 14 * a;
                for (int b : new int[] {20, 38}) column(b * s, z, 8, TRIM);
                festoon(29 * s, z, true, 9, 5, "dark_oak_slab@top", RED);
            }
            for (int i = -3; i <= 3; i++) {
                int z = 11 * i;
                gate(42 * s, z, 3);
            }
        }
    }

    private static String stair(int i, int k) {
        return Math.abs(i) > Math.abs(k)
                ? (i < 0 ? "deepslate_tile_stairs@east" : "deepslate_tile_stairs@west")
                : (k < 0 ? "deepslate_tile_stairs@south" : "deepslate_tile_stairs@north");
    }

    // A shallow hip with a dark fascia and lifted corners, below the next storey.
    private void roof(int x, int z, int y, int r) {
        for (int i = -r; i <= r; i++)
            for (int k = -r; k <= r; k++) {
                int d = Math.max(Math.abs(i), Math.abs(k));
                int corner = Math.min(Math.abs(i), Math.abs(k));
                int rise = Math.min(2, (r - d) / 2);
                boolean up = corner >= r - 1;
                int h = y + rise + (up ? 1 : 0);
                if (d == r) at(x + i, h - 1, z + k, "dark_oak_slab@top");
                if (d < r && d >= r - 3 && corner < r - 2)
                    at(x + i, h - 1, z + k, corner == d ? POST : TRIM);
                String surface =
                        corner == r
                                ? "polished_blackstone_brick_wall"
                                : d == corner || (r - d) % 2 == 1 || rise >= 2 ? TILE : stair(i, k);
                at(x + i, h, z + k, surface);
                if (corner == r - 1 && d == r) at(x + i, h, z + k, TILE);
            }
        box(x - r + 3, y + 1, z - r + 3, x + r - 3, y + 1, z + r - 3, TRIM);
    }

    // Ridge and verge are separate from the tower silhouette.
    private void gable(int x, int z, String color) {
        for (int k = -8; k <= 8; k++) {
            int y = 6 + (8 - Math.abs(k)) / 2;
            for (int a : SIDES) {
                if (Math.abs(k) <= 6) {
                    box(x + a * 6, 5, z + k, x + a * 6, y - 1, z + k, PANEL);
                    if (k % 3 == 0) box(x + a * 6, 5, z + k, x + a * 6, y - 1, z + k, TRIM);
                    at(x + a * 6, 6, z + k, POST);
                }
                at(x + 7 * a, y - 1, z + k, TRIM);
                at(x + 8 * a, y, z + k, TILE);
                if (k == 0) at(x + 8 * a, y + 1, z, "deepslate_tile_wall");
            }
            box(x - 7, y, z + k, x + 7, y, z + k, k % 2 == 0 && k != 0 ? stair(0, k) : TILE);
            if (Math.abs(k) == 8) box(x - 7, 5, z + k, x + 7, 5, z + k, "dark_oak_slab@top");
        }
        box(x - 7, 11, z, x + 7, 11, z, "deepslate_tile_slab");
        for (int a : SIDES) {
            int e = z + a * 7;
            box(x - 6, 5, e, x + 6, 5, e, TRIM);
            box(x - 1, 4, e, x + 1, 4, e, color);
            for (int b : SIDES) {
                column(x + b * 6, e, 5, POST);
                at(x + 6 * b, 1, e, "polished_blackstone");
                at(x + 4 * b, 4, e, color);
                at(x + 4 * b, 3, e, "lantern@hanging");
            }
        }
    }

    private void gate(int x, int z, int width) {
        for (int a : SIDES) {
            column(x + width * a, z, 7, POST);
            at(x + width * a, 1, z, TILE);
            at(x + (width - 1) * a, 5, z, WARM);
            at(x + (width - 1) * a, 4, z, RED);
        }
        box(x - width - 1, 6, z, x + width + 1, 6, z, RED);
        box(x - width - 2, 7, z, x + width + 2, 7, z, TILE);
        at(x, 6, z, GOLD);
    }

    private void stall(int x, int z, int sign) {
        int c = rng.nextInt(3);
        for (int dx = -3; dx <= 3; dx++) {
            String shade =
                    (dx & 1) == 0
                            ? WHITE
                            : c == 0 ? RED : c == 1 ? "yellow_concrete" : "light_blue_concrete";
            box(x + dx, 4, z - 2, x + dx, 4, z + 2, shade);
            at(x + dx, 3, z + sign * 2, shade);
            at(x + dx, 1, z + sign, WOOD);
        }
        for (int i : SIDES) for (int k : SIDES) column(x + 3 * i, z + k, 4, TRIM);
        at(x + 1, 2, z + sign, c == 0 ? "melon" : c == 1 ? "dried_kelp_block" : "loom");
        at(x - 1, 2, z + sign, c == 0 ? "hay_block" : c == 1 ? "pumpkin" : "yellow_wool");
        at(x, 3, z, WARM);
    }

    private void shop(int x, int z, int s) {
        box(x - 5, 0, z - 5, x + 5, 0, z + 5, "bamboo_planks");
        box(x - 1, 0, z - 5, x + 1, 0, z + 5, WOOD);
        String name = district(x, z, 6, s);
        String color =
                switch (name) {
                    case "茶寮" -> "green_wool";
                    case "当铺" -> "yellow_wool";
                    case "驿馆" -> "blue_wool";
                    case "绢伞铺" -> "pink_wool";
                    case "灯纸坊" -> "orange_wool";
                    default -> "red_wool";
                };
        for (int a : SIDES) {
            int dx = x + 6 * a, dz = z + 6 * a;
            for (int b : SIDES) {
                for (int k = 2; k <= 6; k++) {
                    int px = x + b * k, pz = z + b * k;
                    boolean pillar = k == 2 || k == 6;
                    box(px, 1, dz, px, 5, dz, pillar ? POST : TRIM);
                    box(dx, 1, pz, dx, 5, pz, pillar ? POST : TRIM);
                    if (!pillar) {
                        box(px, 2, dz, px, 3, dz, k == 4 ? PANEL : "white_stained_glass");
                        box(dx, 2, pz, dx, 3, pz, k == 4 ? "dark_oak_fence" : PANEL);
                        at(px, 1, dz, "polished_deepslate");
                        at(dx, 1, pz, "polished_deepslate");
                    }
                }
                int u = x + 4 * a, v = z + 4 * b;
                switch (name) {
                    case "茶寮" -> {
                        at(u, 1, v, "spruce_slab@top");
                        at(u + a, 1, v, a < 0 ? "dark_oak_stairs@west" : "dark_oak_stairs@east");
                        at(u - a, 1, v, a > 0 ? "dark_oak_stairs@west" : "dark_oak_stairs@east");
                        at(u, 2, v, "flower_pot");
                    }
                    case "当铺" -> {
                        box(u + a, 1, v, u + a, 3, v - b, "bookshelf");
                        at(u, 1, v, "chiseled_polished_blackstone");
                        at(u, 2, v, "raw_gold_block");
                    }
                    case "驿馆" -> {
                        box(u, 1, v, u, 1, v - b, "white_wool");
                        at(u, 1, v - b, "light_blue_wool");
                        at(u + a, 1, v, WOOD);
                        at(u + a, 2, v, "lantern");
                    }
                    case "绢伞铺" -> {
                        column(u, v, 3, "bamboo_fence");
                        disk(u, 4, v, 1, a == b ? color : "red_wool");
                        at(u, 5, v, "bamboo_slab");
                    }
                    case "灯纸坊" -> {
                        at(u, 1, v, "loom");
                        box(u + a, 1, v, u + a, 2, v, a == b ? color : "white_wool");
                        at(u, 4, v, RED);
                        at(u, 3, v, "lantern@hanging");
                    }
                    default -> {
                        box(u, 1, v, u + a, 1, v - b, TRIM);
                        box(u + a, 2, v, u + a, 4, v, color);
                        at(u, 2, v, "chiseled_red_sandstone");
                    }
                }
            }
            box(x - 1, 4, dz, x + 1, 5, dz, TRIM);
            box(dx, 4, z - 1, dx, 5, z + 1, POST);
            box(dx, 5, z - 6, dx, 5, z + 6, TRIM);
            box(x - 5, 5, z + 4 * a, x + 5, 5, z + 4 * a, TRIM);
        }
        box(x - 6, 5, z, x + 6, 5, z, TRIM);
        at(x, 4, z, "lantern@hanging");
        gable(x, z, color);
    }

    private void cherry(int x, int z) {
        int h = 6 + rng.nextInt(3);
        column(x, z, h, "cherry_log");
        for (int k : SIDES) {
            box(x, h - 2, z, x + 2 * k, h - 2, z, "cherry_log");
            at(x + k * 2, h - 3, z, WARM);
            box(x + k * 2, h - 2, z, x + 2 * k, h, z + 2 * k, "cherry_log");
            disk(x + 2 * k, h - 1, z + 2 * k, 2, PINK);
            disk(x + 2 * k, h, z + 2 * k, 3, PINK);
            at(x + 3 * k, h - 2, z + k, PINK);
            at(x + 3 * k, h - 1, z + 4 * k, PINK);
        }
        disk(x, h + 1, z, 4, PINK);
        disk(x + flip, h + 2, z + 1, 2, PINK);
        for (int a : SIDES) {
            at(x + a, h + 2, z - 1, PINK);
            at(x + a * 3, h + 1, z + a * 2, PINK);
        }
    }
}
