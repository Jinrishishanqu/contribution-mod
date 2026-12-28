package cn.contribution.raid.world;

import java.util.Random;

/** A double loop above a ground route, rooted at four great trees. */
final class CrownGarden extends ExpeditionBuilder {
    private static final String BARK = "jungle_log",
            LEAF = "jungle_leaves",
            BLOSSOM = "flowering_azalea_leaves",
            PLANK = "jungle_planks",
            SHRUB = "azalea_leaves";

    CrownGarden(RaidLayout l, Random rng) {
        super(l, rng, "药草园", "种仓", "蜂巢", "观鸟台", "藤编坊", "雨水井");
    }

    @Override
    String floor(int x, int z) {
        if (Math.abs(x) < 2 || Math.abs(z) < 2 || Math.abs(x) > 40 || Math.abs(z) > 41)
            return rng.nextInt(6) == 0 ? "rooted_dirt" : "packed_mud";
        int wave = Math.floorMod(x / 3 + z / 4 + (x * z) / 27, 9);
        return wave < 2 ? "rooted_dirt" : wave == 4 ? "mossy_cobblestone" : "moss_block";
    }

    @Override
    void landscape() {
        core("古树心室", 6, 6);
        // Four buttresses frame a walk-through trunk rather than a wall around the boss.
        for (int i : SIDES)
            for (int k : SIDES) {
                int x = i * 4, z = k * 4;
                box(x - i, 1, z - k, x + i, 13, z + k, BARK);
                for (int step = 0; step < 6; step++) {
                    int h = 8 - step;
                    at(x + step * i, h, z, BARK);
                    at(x, h, z + step * k, BARK);
                }
                at(x, 3, z - 2 * k, WARM);
                // Buttress roots taper to a path-width opening. Leave the core caches accessible.
                for (int q = 1; q <= 4; q++) {
                    column(x + i * (1 + q), z - k, 5 - q, BARK);
                    column(x - i, z + k * (1 + q), 5 - q, BARK);
                    if (q % 2 == 0) at(x + i * (1 + q), 1, z, SHRUB);
                }
                // Choose a different branch height for each quadrant, with a hanging blossom.
                int twig = 11 + rng.nextInt(3);
                box(i * 6, twig, k * 4, i * 9, twig, k * 4, BARK);
                box(i * 9, twig, k * 4, i * 9, twig + 1, k * 7, BARK);
                disk(i * 9, twig + 1, k * 7, 3, LEAF);
                disk(i * 9, twig, k * 7, 2, BLOSSOM);
                box(i * 9, twig - 2, k * 7, i * 9, twig - 1, k * 7, SHRUB);
                at(i * 9, twig - 3, k * 7, WARM);
                tree(i * 12, k * 14, 13 + rng.nextInt(3), 5);
                // Straddle the walking deck with a pair of trunk supports.
                for (int arm : SIDES) {
                    column(i * 12 + arm * 3, k * 14 + 3 * k, 9, BARK);
                    box(i * 12 + arm * 3, 9, k * 14 + 3 * k, i * 12 + arm, 9, k * 14, BARK);
                    at(i * 12 + arm * 3, 6, k * 14 + 2 * k, WARM);
                }
                tree(i * (23 + rng.nextInt(2)), k * 19, 9 + rng.nextInt(4), 4);
                tree(i * (37 + rng.nextInt(3)), k * 21, 10 + rng.nextInt(4), 5);
                tree(i * 48, k * 29, 11 + rng.nextInt(3), 4);
                tree(i * 24, k * 47, 10 + rng.nextInt(4), 4);
                tree(i * 10, k * 46, 7 + rng.nextInt(4), 3);
                tree(i * 14, k * 27, 10 + rng.nextInt(4), 5);
                // Fern cover and roots, staggered between paths.
                for (int a = 0; a < 4; a++) {
                    int px = i * (7 + 3 * a), pz = k * (19 + rng.nextInt(3));
                    box(px, 1, pz, px + 1, 1, pz + 1, SHRUB);
                    at(px, 2, pz, rng.nextBoolean() ? BLOSSOM : LEAF);
                }
            }
        for (int y = 12; y <= 16; y++)
            disk(0, y, 0, 10 - Math.abs(14 - y) * 2, y == 14 ? BLOSSOM : LEAF);
        for (int i : SIDES)
            for (int k : SIDES) {
                int dy = rng.nextInt(2);
                disk(i * 5, 14 + dy, k * 4, 6, SHRUB);
                disk(i * 5, 15 + dy, k * 4, 5, LEAF);
                disk(i * 6, 16 + dy, k * 4, 4, BLOSSOM);
                disk(i * 6, 17 + dy, k * 4, 2, LEAF);
            }
        box(-2, 10, -2, 2, 11, 2, BARK);
        box(-1, 9, -1, 1, 10, 1, WARM);
        at(0, 8, 0, "honey_block");
        for (int s : SIDES) {
            int pz = flip * 6 * s;
            disk(33 * s, 0, pz, 4, "rooted_dirt");
            for (int i : SIDES)
                for (int k : SIDES) {
                    int x = 33 * s + i * 5, z = pz + k * 5;
                    column(x, z, 7, BARK);
                    at(x, 3, z, WARM);
                }
            disk(33 * s, 7, pz, 7, LEAF);
            disk(33 * s, 8, pz, 5, BLOSSOM);
            control(s, 20 * s, 10 * s);
            for (int x : new int[] {-31, 0, 31}) camp(x, s * (30 + rng.nextInt(-1, 2)), s);
            for (int a = 0; a < 4; a++) {
                tree(48 * s, (a * 13 - 20), 9 + rng.nextInt(5), 3);
            }
        }
        for (int s : SIDES) {
            // The inner lane crosses the tree trunks. Cut the deck and leave canopy above it.
            for (int x : SIDES) box(x * 12 - 2, 5, s * 14 - 2, x * 12 + 2, 8, s * 14 + 2, null);
            bridge(0, s * 14, true, 32, PLANK, "jungle_fence_ew");
            box(s * 12 - 1, 5, -14, s * 12 + 1, 5, 14, PLANK);
            for (int k = -12; k <= 12; k++) {
                at(13 * s, 6, k, "jungle_fence_ns");
                if (k % 6 == 0) at(11 * s, 6, k, WARM);
            }
            for (int dx : SIDES) box(12 * dx - 1, 6, 14 * s - 1, 12 * dx + 1, 7, 14 * s + 1, null);
            loft(s * 8, 14 * s);
            int ax = s * 22, bz = s * 14;
            box(ax - 2, 5, bz - 2, ax + 2, 5, bz + 2, PLANK);
            box(ax - 2, 6, bz - 2, ax + 2, 8, bz + 2, null);
            power(s, ax, bz + s, 6);
        }
    }

    private void tree(int x, int z, int h, int spread) {
        column(x, z, h, BARK);
        for (int a : SIDES) {
            at(x + a, 1, z, BARK);
            at(x, 1, z + a, BARK);
            box(x, h - 3, z, x + a * 2, h - 3, z + a, BARK);
            box(x + 2 * a, h - 3, z + a, x + 2 * a, h - 1, z + a, BARK);
            at(x + 2 * a, h - 4, z + a, WARM);
            int d = 2 + rng.nextInt(3);
            box(x + a * (spread - 1), h - d, z, x + a * (spread - 1), h - 1, z, LEAF);
        }
        disk(x, h - 1, z, spread - 1, LEAF);
        disk(x, h, z, spread, rng.nextBoolean() ? SHRUB : LEAF);
        disk(x, h + 1, z, spread - 1, rng.nextBoolean() ? BLOSSOM : LEAF);
        disk(x + flip, h + 2, z, spread - 2, LEAF);
        for (int i : SIDES)
            for (int k : SIDES) {
                int y = h + rng.nextInt(2) - 1;
                int side = Math.min(spread - 2, 3);
                disk(x + i * side, y, z + k * side, 2, i == k ? BLOSSOM : LEAF);
                if (rng.nextBoolean()) {
                    at(x + i * side, y - 1, z + k * (side + 1), LEAF);
                    at(x + i * side, y - 2, z + k * (side + 1), SHRUB);
                }
            }
    }

    private void camp(int x, int z, int side) {
        for (int i : SIDES)
            for (int k : SIDES) {
                column(x + 5 * i, z + 5 * k, 5, BEAM);
                at(x + 4 * i, 1, z + 4 * k, k == 1 ? "composter" : "bookshelf");
                at(x + 4 * i, 2, z + 4 * k, SHRUB);
                at(x + 4 * i, 4, z + 4 * k, WARM);
            }
        box(x - 5, 1, z + side * 5, x + 5, 3, z + side * 5, PLANK);
        box(x - 6, 5, z - 6, x + 6, 5, z + 6, LEAF);
        box(x - 5, 6, z - 5, x + 5, 6, z + 5, SHRUB);
        box(x - 3, 7, z - 3, x + 3, 7, z + 3, BLOSSOM);
        for (int a : SIDES) {
            int b = x + a * 5;
            box(b, 1, z - 4, b, 1, z + 4, "mossy_cobblestone");
            box(b, 2, z - 4, b, 2, z - 2, LEAF);
        }
        int gapSide = rng.nextBoolean() ? 1 : -1;
        box(x + gapSide * 5, 1, z - 1, x + gapSide * 5, 3, z + 1, null);
        box(x - 5, 4, z, x + 5, 4, z, BEAM);
        box(x, 4, z - 5, x, 4, z + 5, BEAM);
        at(x, 4, z, WARM);
        String room = district(x, z, 5, side);
        for (int i : SIDES)
            for (int k : SIDES) {
                int u = x + i * 4, v = z + k * 4;
                switch (room) {
                    case "药草园" -> {
                        at(u, 1, v, "composter");
                        at(u, 2, v, BLOSSOM);
                        at(u - i, 1, v, "moss_block");
                    }
                    case "种仓" -> {
                        box(u, 1, v, u - i, 1, v, "hay_block");
                        at(u, 2, v, "pumpkin");
                    }
                    case "蜂巢" -> {
                        box(u, 1, v, u, 2, v, "honeycomb_block");
                        at(u - i, 1, v, "honey_block");
                    }
                    case "观鸟台" -> {
                        column(u, v, 4, BEAM);
                        box(u - i, 3, v, u - 2 * i, 3, v, "jungle_slab");
                    }
                    case "藤编坊" -> {
                        at(u, 1, v, "loom");
                        at(u, 2, v, "green_wool");
                        at(u - i, 1, v, "bamboo_block");
                    }
                    default -> {
                        box(u, 1, v, u - i, 1, v, "mossy_stone_bricks");
                        at(u, 2, v, "blue_stained_glass");
                    }
                }
            }
    }
}
