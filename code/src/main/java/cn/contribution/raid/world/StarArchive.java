package cn.contribution.raid.world;

import java.util.Random;

/** A five by five book maze built on the same reusable footprint as the open-air districts. */
final class StarArchive extends ExpeditionBuilder {
    private static final String BLUE = "blue_terracotta",
            INK = "polished_blackstone_bricks",
            BRASS = "waxed_cut_copper",
            OAK = "dark_oak_planks",
            BOOK = "bookshelf",
            VIOLET = "amethyst_block",
            CHALK = "smooth_quartz",
            BEACON = "pearlescent_froglight";
    private static final int HALF = 8, PITCH = 2 * HALF;

    StarArchive(RaidLayout l, Random rng) {
        super(l, rng, "抄经室", "禁书廊", "制图厅", "黄铜工坊", "星盘室", "旧卷库");
    }

    @Override
    String floor(int x, int z) {
        if (Math.max(Math.abs(x), Math.abs(z)) > 40)
            return (x + z) % 9 == 0 ? "polished_tuff" : "tuff_bricks";
        int i = Math.abs(x), k = Math.abs(z);
        int d = Math.max(Math.abs((i + HALF) % PITCH - HALF), Math.abs((k + HALF) % PITCH - HALF));
        if (d == 6) return BRASS;
        if (i % PITCH <= 1 || k % PITCH <= 1 || i % PITCH == PITCH - 1 || k % PITCH == PITCH - 1)
            return Math.floorMod(x + z, 8) == 0 ? "purple_terracotta" : BLUE;
        return (i + k) % 7 == 0 ? "spruce_planks" : OAK;
    }

    @Override
    void landscape() {
        // The layout stream is independent from every decoration/loot roll.
        var graph = new ArchivePlan(new Random(l.seed() ^ 0x4516A295L));
        for (int x = 0; x < ArchivePlan.SIZE; x++)
            for (int z = 0; z < ArchivePlan.SIZE; z++) {
                int u = (x - 2) * PITCH, v = (z - 2) * PITCH;
                boolean archive = v != 0 && Math.abs(v) == 32 && u % 32 == 0;
                if (x == 0) wall(u - HALF, v, false, v == 0);
                if (z == 0) wall(u, v - HALF, true, false);
                wall(u + HALF, v, false, x == 4 ? v == 0 : graph.open(x, z, 1));
                wall(u, v + HALF, true, z == 4 ? false : graph.open(x, z, 2));
                if (u == 0 && v == 0) observatory();
                else if (Math.abs(u) == 32 && v == 0) vault(u);
                else if (archive) readingRoom(u, v);
                else stacks(u, v);
            }
        for (int s : SIDES) {
            int x = 16 * s;
            bridge(x, 0, false, 23, OAK, "dark_oak_slab");
            loft(x, -6 * s);
            control(s, s * 20, 0);
            for (int b : SIDES) {
                int y = 9 + rng.nextInt(4);
                box(x - 2, y, 16 * b - 2, x + 2, y, 16 * b + 2, BRASS);
                box(x - 1, y + 1, 16 * b - 1, x + 1, y + 1, 16 * b + 1, INK);
                at(x, y + 2, 16 * b, BEACON);
                for (int i : SIDES)
                    for (int k : SIDES) {
                        box(x + i * 2, 9, 16 * b + 2 * k, x + i * 2, y, 16 * b + k * 2, OAK);
                        box(x + i * 3, 8, 16 * b + k * 3, x + i * 2, 8, 16 * b + k * 2, BRASS);
                    }
                // Break up the long patrol lane outside the rooms.
                for (int a : new int[] {9, 25, 35}) {
                    int cx = (45 + rng.nextInt(3)) * s, cz = b * a;
                    box(cx, 1, cz, cx + 2 * s, 2, cz, INK);
                    column(cx, cz, 4, OAK);
                    at(cx, 4, cz, LIGHT);
                }
            }
        }
    }

    private void wall(int x, int z, boolean alongX, boolean door) {
        for (int t = -HALF; t <= HALF; t++) {
            int u = x + (alongX ? t : 0), v = z + (alongX ? 0 : t);
            boolean landing = alongX && Math.abs(x) == 16 && Math.abs(z) == 24;
            if (door && Math.abs(t) < (landing ? 3 : 2)) {
                at(u, 0, v, t == 0 ? BRASS : BLUE);
                continue;
            }
            boolean beam = Math.abs(t) == 2 || Math.abs(t) == HALF;
            column(u, v, 4, beam ? OAK : BOOK);
            if (beam) {
                at(u, 1, v, INK);
                at(u, 4, v, BRASS);
            } else if (Math.abs(t) == 5) {
                at(u, 3, v, WARM);
            }
            if (Math.abs(t) == HALF) {
                column(u, v, 7, INK);
                at(u, 6, v, BRASS);
                at(u, 7, v, BEACON);
            }
        }
        // A white lintel marks an opening; a closed shelf gets no such marker.
        for (int t = -7; t <= 7; t++) {
            int u = x + (alongX ? t : 0), v = z + (alongX ? 0 : t);
            at(u, 5, v, door && Math.abs(t) <= 2 ? CHALK : INK);
            if (door && Math.abs(t) == 2) at(u, 4, v, LIGHT);
        }
    }

    private void vault(int x) {
        int s = Integer.signum(x);
        power(s, x, 0);
        for (int i : SIDES)
            for (int k : SIDES) {
                int u = x + i * 5, v = k * 5;
                column(u, v, 8, INK);
                at(u, 3, v, VIOLET);
                box(u, 8, 0, u, 8, v, BRASS);
                box(x, 8, v, u, 8, v, BRASS);
                box(u - i, 1, v, u - i, 2, v, BOOK);
                at(u - i, 3, v, "lantern");
            }
        for (int h = 9; h <= 12; h++) {
            int extent = 14 - h;
            for (int i : SIDES) {
                box(x - extent, h, extent * i, x + extent, h, extent * i, BLUE);
                box(x + extent * i, h, -extent, x + extent * i, h, extent, BLUE);
            }
        }
        disk(x, 13, 0, 2, BRASS);
        at(x, 14, 0, BEACON);
        for (int i : SIDES) box(x + 2 * i, 9, 0, x + 2 * i, 11, 0, "purple_stained_glass");
    }

    private void readingRoom(int x, int z) {
        String purpose = district(x, z, 8, Integer.signum(z));
        for (int a : SIDES)
            for (int b : SIDES) {
                int u = x + 5 * a, v = z + 5 * b;
                column(u, v, 8, OAK);
                at(u, 4, v, WARM);
                box(u - a, 1, v, u - 2 * a, 1, v, "spruce_slab@top");
                box(u, 1, v - b, u, 4, v - 2 * b, BOOK);
                at(
                        u - a,
                        2,
                        v,
                        switch (purpose) {
                            case "抄经室" -> "lantern";
                            case "禁书廊" -> "gilded_blackstone";
                            case "制图厅" -> "cartography_table";
                            case "黄铜工坊" -> BRASS;
                            case "星盘室" -> VIOLET;
                            default -> BOOK;
                        });
                box(u, 8, z, u, 8, v, OAK);
                box(x, 8, v, u, 8, v, OAK);
                box(x + a * 4, 7, z + b * 4, u, 7, v, BRASS);
                at(x + a * 4, 6, z + b * 4, "lantern@hanging");
            }
        for (int i = -5; i <= 5; i++) {
            int h = 9 + (5 - Math.abs(i)) / 2;
            box(
                    x + i,
                    h,
                    z - 5,
                    x + i,
                    h,
                    z + 5,
                    Math.abs(i) % 2 == 0 ? INK : "purple_stained_glass");
        }
    }

    // Rotate room corners while always retaining a walkable cross through the sockets.
    private void stacks(int x, int z) {
        int shift = rng.nextInt(4);
        for (int a : SIDES)
            for (int b : SIDES) {
                int u = x + a * 5, v = z + b * 5;
                int piece = (shift + (a > 0 ? 2 : 0) + (b > 0 ? 1 : 0)) % 4;
                if (piece == 0) {
                    box(u - a, 1, v, u + a, 1, v, "dark_oak_slab@top");
                    at(u, 2, v, "lantern");
                } else if (piece == 1) {
                    box(u, 1, v, u, 3, v - 2 * b, BOOK);
                    box(u, 1, v, u - 2 * a, 3, v, BOOK);
                    at(u, 4, v, BRASS);
                } else if (piece == 2) {
                    column(u, v, 5, "chiseled_tuff_bricks");
                    at(u, 4, v, VIOLET);
                    at(u, 6, v, BEACON);
                } else {
                    box(u, 1, v, u - a, 2, v - b, OAK);
                    at(u, 3, v, "lantern");
                }
                if (Math.abs(x) == 16 && Math.abs(z) == 16) column(x + 3 * a, z + 3 * b, 7, OAK);
            }
    }

    private void observatory() {
        core("天球仪", 6, 6);
        for (int a : SIDES)
            for (int b : SIDES) {
                column(a * 5, b * 5, 9, INK);
                at(a * 5, 3, b * 5, LIGHT);
                at(a * 5, 7, b * 5, GOLD);
                box(a * 5, 9, 0, a * 5, 9, 5 * b, BRASS);
                box(0, 9, 5 * b, a * 5, 9, b * 5, BRASS);
            }
        // Three tilted star rings surround a luminous sphere above the central reading hall.
        for (int i = -7; i <= 7; i++)
            for (int k = -7; k <= 7; k++) {
                int r = i * i + k * k;
                if (r >= 41 && r <= 53) {
                    at(i, 10, k, r % 4 == 1 ? GOLD : BRASS);
                    at(i, 12 + k / 2, k, CHALK);
                }
                if (r >= 22 && r < 33) at(i, 12 + k, 0, k % 3 == 0 ? BEACON : BRASS);
            }
        for (int h = -2; h <= 2; h++)
            disk(0, 12 + h, 0, 3 - Math.abs(h), h % 2 == 0 ? VIOLET : BEACON);
        box(0, 7, 0, 0, 10, 0, "end_rod");
        at(0, 6, 0, BEACON);
    }

    @Override
    void service(int s, int b) {
        trail(28 * s, 32 * b, true);
        trail(15 * s, 34 * b, false);
    }
}
