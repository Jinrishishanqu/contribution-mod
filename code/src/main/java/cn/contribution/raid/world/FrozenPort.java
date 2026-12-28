package cn.contribution.raid.world;

import java.util.Random;

/** A frozen basin between a long ship and the quays. Gantries form two elevated crossings. */
final class FrozenPort extends ExpeditionBuilder {
    private static final String HULL = "deepslate_tiles",
            PLATE = "light_gray_concrete",
            SNOW = "snow_block",
            NAVY = "blue_concrete",
            COPPER = "waxed_oxidized_cut_copper",
            BRASS = "waxed_cut_copper",
            ICE = "blue_ice",
            GLASS = "light_blue_stained_glass";
    private static final int SHIP = -17;

    FrozenPort(RaidLayout l, Random rng) {
        super(l, rng, "冻品仓", "信标棚", "救生艇坞", "储油间", "罐头工场", "鱼市");
    }

    @Override
    String floor(int x, int z) {
        if (x > 22 || x < -41 || Math.abs(z) > 40)
            return Math.floorMod(x - z, 7) == 0 ? "polished_andesite" : "smooth_stone";
        if (Math.abs(z) == 39 || x == 22 || x == -40) return SNOW;
        if (Math.abs(z - 1) <= 1 || Math.abs(z + 19) <= 1) return WOOD;
        int vein = Math.floorMod(x / 2 - z / 3 + (x * z) / 53, 11);
        return vein < 2 ? SNOW : vein < 5 ? "packed_ice" : ICE;
    }

    @Override
    void landscape() {
        hull();
        // The two cargo holds share one hull but face away from the bridge.
        cabin(SHIP, -26, -1, 6, true);
        cabin(SHIP, 8, 1, 6, true);
        for (int s : SIDES) {
            int districtZ = (27 + rng.nextInt(3)) * s;
            cabin(35, districtZ, s, 7, false);
            camp(4 + rng.nextInt(-1, 2), 33 * s, s);
            crane(25, s > 0 ? 14 : -31);
            for (int z : new int[] {5, 16, 24, 36}) {
                int x = s < 0 ? -35 : 14;
                if (s < 0 && (z == 16 || z == 5)) continue;
                floe(x + rng.nextInt(-2, 3), z * s, rng.nextInt(2, 4));
            }
            for (int k : SIDES) {
                // Fragmented ice and bundled freight break up cross-basin bow shots.
                if (s < 0) floe(-33, 27 * k, 3);
                int x = 5 + 6 * s;
                int z = 10 * k;
                if (k < 0 || s > 0) floe(x, z, rng.nextInt(2, 4));
                box(26, 1, k * 6 + s, 29, 2, k * 6 + s, s > 0 ? COPPER : BRASS);
                at(27, 3, k * 6 + s, PLATE);
            }
            for (int z = -36; z <= 36; z += 8) lamp(s < 0 ? -41 : 23, z, 4, PLATE);
        }
        power(-1, -36, -10);
        power(1, 36, 3);
        lighthouse(-36, -10);
        lighthouse(36, 3);
        for (int z : new int[] {-19, 1}) {
            bridge(6, z, true, 17, PLATE, "dark_oak_slab");
            loft(z < 0 ? 2 : 10, z);
            for (int x : new int[] {-1, 12, 18}) {
                box(x, 1, z - 1, x, 4, z - 1, HULL);
                box(x, 1, z + 1, x, 4, z + 1, HULL);
                at(x, 4, z, LIGHT);
            }
        }
        control(-1, -4, 7);
        control(1, 20, -11);
    }

    private void hull() {
        for (int z = -36; z <= 16; z++) {
            int radius = Math.min(10, Math.min(1 + z + 36, 8 + 16 - z));
            box(SHIP - radius, 0, z, SHIP + radius, 0, z, WOOD);
            for (int s : SIDES) {
                int edge = SHIP + radius * s;
                column(edge, z, 4, HULL);
                at(edge, 2, z, NAVY);
                at(edge, 4, z, PLATE);
                if (z % 4 == 0) at(edge, 3, z, LIGHT);
            }
        }
        box(SHIP - 8, 1, 16, SHIP + 8, 4, 16, HULL);
        for (int z : new int[] {-26, -10, 9})
            for (int s : SIDES) {
                int x = SHIP + 10 * s;
                box(x, 1, z - 1, x, 3, z + 1, null);
                box(x - 2, 0, z - 1, x + 2, 0, z + 1, BRASS);
            }
        box(SHIP - 2, 1, 16, SHIP + 2, 3, 16, null);
        core("驾驶室", SHIP, -9, 6, 5);
        for (int i : SIDES)
            for (int k : SIDES) {
                int x = SHIP + 7 * i, z = -9 + 5 * k;
                column(x, z, 8, PLATE);
                at(x, 3, z, LIGHT);
                box(x, 6, z, x, 6, -9, PLATE);
                box(x, 6, z, SHIP, 6, z, PLATE);
                box(SHIP + 3 * i, 1, -9 + 3 * k, SHIP + 4 * i, 2, -9 + 3 * k, NAVY);
            }
        for (int h = 7; h <= 10; h++) {
            for (int s : SIDES) {
                int w = h == 10 ? 8 : 7;
                box(SHIP - w, h, -9 + 5 * s, SHIP + w, h, -9 + 5 * s, h == 8 ? GLASS : PLATE);
                box(SHIP + w * s, h, -14, SHIP + w * s, h, -4, h == 8 ? GLASS : PLATE);
            }
        }
        box(SHIP - 7, 10, -14, SHIP + 7, 10, -4, PLATE);
        box(SHIP - 2, 11, -9, SHIP + 2, 15, -6, NAVY);
        box(SHIP - 2, 14, -9, SHIP + 2, 14, -6, "red_concrete");
        box(SHIP - 2, 15, -9, SHIP + 2, 15, -6, HULL);
        box(SHIP, 11, -13, SHIP, 17, -13, PLATE);
        box(SHIP - 3, 14, -13, SHIP + 3, 14, -13, PLATE);
        at(SHIP, 18, -13, LIGHT);
        for (int s : SIDES) at(SHIP + 3 * s, 15, -13, "red_concrete");
    }

    private void cabin(int x, int z, int side, int r, boolean hold) {
        String paint = hold ? NAVY : COPPER;
        for (int s : SIDES) {
            int u = x + s * r, v = z + s * r;
            box(x - r, 1, v, x + r, 4, v, paint);
            box(u, 1, z - r, u, 4, z + r, paint);
            box(x - 1, 1, v, x + 1, 3, v, null);
            box(u, 1, z - 1, u, 3, z + 1, null);
            for (int b : SIDES) {
                box(x + 3 * b, 2, v, x + 5 * b, 3, v, GLASS);
                column(x + 4 * b, z + s * 4, 3, rng.nextBoolean() ? BRASS : PLATE);
                at(x + b * r, 4, v, LIGHT);
            }
        }
        for (int a = -r; a <= r; a++) {
            int h = 5 + (r - Math.abs(a)) / 3;
            box(x + a, h, z - r, x + a, h, z + r, a % 4 == 0 ? PLATE : SNOW);
        }
        box(x, 5, z, x, 4 + r / 3, z, PLATE);
        at(x, 5, z, WARM);
        district(x, z, r, side);
    }

    private void camp(int x, int z, int side) {
        for (int i : SIDES) {
            box(x + i * 5, 1, z - 4, x + i * 5, 3, z + 4, SNOW);
            box(x + i * 5, 1, z - 1, x + i * 5, 2, z + 1, null);
            for (int k : SIDES) {
                column(x + i * 4, z + k * 4, 4, BEAM);
                at(x + i * 4, 3, z + k * 4, WARM);
            }
        }
        for (int i = -5; i <= 5; i++) {
            int h = 4 + (5 - Math.abs(i)) / 2;
            box(x + i, h, z - 5, x + i, h, z + 5, i % 2 == 0 ? NAVY : PLATE);
        }
        box(x - 5, 1, z + 5 * side, x + 5, 3, z + 5 * side, WOOD);
        district(x, z, 5, side);
    }

    private void lighthouse(int x, int z) {
        for (int i : SIDES) for (int k : SIDES) column(x + 4 * i, z + 4 * k, 6, PLATE);
        disk(x, 6, z, 6, NAVY);
        for (int y = 7; y <= 12; y++)
            disk(x, y, z, y < 10 ? 3 : 2, y % 4 < 2 ? PLATE : "red_concrete");
        disk(x, 13, z, 4, HULL);
        disk(x, 14, z, 2, GLASS);
        for (int s : SIDES) {
            at(x + 2 * s, 14, z, LIGHT);
            at(x, 14, z + 2 * s, LIGHT);
        }
        disk(x, 15, z, 3, NAVY);
        disk(x, 16, z, 2, SNOW);
        at(x, 17, z, LIGHT);
    }

    private void crane(int x, int z) {
        for (int i : SIDES) for (int k : SIDES) column(x + i * 2, z + k * 2, 7, BRASS);
        box(x - 2, 7, z - 2, x + 2, 8, z + 2, HULL);
        box(x - 1, 9, z - 1, x + 1, 14, z + 1, BRASS);
        box(x - 13, 13, z, x + 4, 13, z, BRASS);
        box(x - 2, 9, z - 2, x + 2, 11, z - 2, GLASS);
        for (int i = 1; i <= 5; i++)
            box(x - 2 * i, 14 - i / 2, z, x - 2 * i + 1, 14 - i / 2, z, BRASS);
        box(x - 12, 8, z, x - 12, 12, z, "iron_bars");
        box(x - 13, 6, z - 1, x - 11, 7, z + 1, NAVY);
        at(x - 12, 5, z, LIGHT);
    }

    private void floe(int x, int z, int height) {
        for (int h = 1; h <= height; h++)
            disk(x, h, z, height - h + 1, h == height ? SNOW : "packed_ice");
    }

    @Override
    void service(int s, int b) {
        trail(44 * s, b * 13, true);
        trail(s < 0 ? -7 : 20, b * 35, false);
    }

    @Override
    void reinforcement(int s, int b) {
        l.post(s < 0 ? -30 : 31, b * 15);
    }
}
