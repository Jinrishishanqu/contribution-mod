package cn.contribution.raid.world;

import static cn.contribution.raid.world.RaidLayout.Kind.SHUTTER;

import java.util.Random;

/** Three long production lanes separated by blast baffles. Hatches bypass the exposed bends. */
final class BlastWorks extends ExpeditionBuilder {
    private static final String IRON = "polished_blackstone_bricks",
            CLAD = "polished_deepslate",
            LINE = "yellow_concrete",
            RED = "red_nether_bricks",
            RUST = "waxed_cut_copper",
            HEAT = "orange_stained_glass",
            SOOT = "deepslate_tiles";

    BlastWorks(RaidLayout l, Random rng) {
        super(l, rng);
    }

    @Override
    String floor(int x, int z) {
        int track = Math.abs(x);
        if (track == 12 || track == 20 || track == 45) return (z & 2) == 0 ? LINE : SOOT;
        if (track == 13 || track == 21 || track == 4) return CLAD;
        return Math.floorMod(x + z / 3, 6) == 2 ? SOOT : "polished_basalt";
    }

    @Override
    void landscape() {
        for (int s : SIDES) {
            baffle(s);
            int z = s * 14;
            bridge(0, z, true, 30, CLAD, IRON);
            loft(s * 7, z);
            for (int b : SIDES) {
                int u = b * 10;
                box(u, 1, z - 1, u, 4, z + 1, IRON);
                at(u, 3, z, WARM);
                crucible(s * 8, 22 * b, 5 + rng.nextInt(4));
                tray(s * 9, b * 5, b);
            }
            // Pour pits remain dry. Each pump only updates its own short rows of magma.
            for (int i = -3; i <= 3; i++)
                for (int k = -1; k <= 1; k++) {
                    at(16 * s + i, 0, -6 * s + k, "magma_block");
                    if (i != 0) at(16 * s + i, 0, -6 * s + 2 * k, k == 0 ? "magma_block" : LINE);
                }
        }
        station(-33, -24, 0);
        station(-34, 23, 1);
        station(0, -33, 2);
        station(0, 32, 3);
        station(31, 2, 4);
        station(30, 35, 5);
        power(-1, -32, -4);
        power(1, 28, 20);
        control(-1, -24, 27);
        control(1, 23, -34);
        for (int i : SIDES) {
            box(-32 + 5 * i, 1, -7, -32 + 5 * i, 4, -1, RUST);
            box(28 + 5 * i, 1, 18, 28 + 5 * i, 3, 22, IRON);
            at(-32 + 5 * i, 3, -5, LIGHT);
            at(28 + 5 * i, 2, 19, LIGHT);
        }
        mill();
    }

    private void baffle(int s) {
        int x = 16 * s;
        for (int i = -24; i <= 52; i++) {
            int z = s * i, h = i % 7 == 0 ? 11 : 8;
            column(x, z, h, IRON);
            at(x, 1, z, CLAD);
            at(x, 4, z, RED);
            at(x, h, z, RUST);
            if (i % 7 == 0) {
                box(x - s, 1, z, x - s, 9, z, CLAD);
                box(x + s, 1, z, x + s, 9, z, CLAD);
                at(x - s, 6, z, WARM);
                at(x + s, 6, z, WARM);
            }
            if (i % 5 == 0) at(x, 3, z, HEAT);
        }
        for (int z : new int[] {-14, 14}) {
            box(x - 1, 6, z - 1, x + 1, 9, z + 1, null);
            box(x - 1, 9, z - 1, x + 1, 9, z + 1, RUST);
            at(x, 9, z, WARM);
        }
        int bend = -6 * s;
        box(x - 1, 1, bend - 1, x + 1, 4, bend + 1, null);
        box(x - 1, 5, bend - 1, x + 1, 5, bend + 1, WARM);
        for (int loc : new int[] {-19, 19, 38}) {
            int z = s * loc;
            for (int i = -1; i <= 1; i++) {
                box(x - 1, 1, z + i, x + 1, 2, z + i, null);
                box(x, 1, z + i, x, 2, z + i, WOOD);
                l.site(x, z + i, SHUTTER, "检修舱门", 0);
                at(x, 3, z + i, i == 0 ? WARM : LINE);
            }
        }
    }

    private void station(int x, int z, int index) {
        String name =
                switch (index) {
                    case 0 -> "坯料场";
                    case 1 -> "锻压线";
                    case 2 -> "装渣站";
                    case 3 -> "装料台";
                    case 4 -> "检修区";
                    default -> "冷铸池";
                };
        l.zone(x, z, name);
        int reverse = rng.nextBoolean() ? 1 : -1;
        cache(x + reverse * 3, z - 2, 0, name + "周转箱");
        cache(x - reverse * 3, z + 2, 1, name + "样本");
        cache(x, z - 4, 1, name + "工具");
        l.post(x, z + 1);
        for (int a : SIDES)
            for (int b : SIDES) {
                int u = x + 5 * a, v = z + 5 * b;
                if (index % 2 == 0) {
                    box(u, 1, v, u - 2 * a, 2, v, b == 1 ? IRON : RUST);
                    column(u, v, 6, IRON);
                    box(u, 6, z, u, 6, v, RUST);
                    box(x, 6, v, u, 6, v, RUST);
                    at(u, 4, v, WARM);
                } else {
                    box(u, 1, v, u, 2, v - b * 2, RED);
                    box(u, 3, v, u, 3, v - b * 2, HEAT);
                    box(u - a, 1, v, u - 3 * a, 1, v, CLAD);
                }
            }
        if (index % 2 == 0) {
            box(x - 4, 7, z - 3, x + 4, 7, z + 3, SOOT);
            box(x - 2, 6, z - 1, x + 2, 6, z + 1, WARM);
            box(x - 1, 4, z - 1, x + 1, 5, z + 1, IRON);
        } else {
            box(x - 2, 0, z - 3, x + 2, 0, z + 3, RUST);
            for (int i = -2; i <= 2; i++) at(x + i, 0, z, HEAT);
        }
    }

    private void mill() {
        int x = 32, z = -25;
        core("高炉炉底", x, z, 6, 6);
        for (int a : SIDES)
            for (int b : SIDES) {
                int u = x + 5 * a, v = z + 4 * b;
                box(u - a, 1, v, u, 8, v + b, CLAD);
                box(u, 4, v, u, 5, v + b, WARM);
                box(u, 7, v, x, 8, v, RED);
                box(u, 7, v, u, 8, z, RED);
                crucible(x + 9 * a, z + 7 * b, 11 + rng.nextInt(4));
            }
        for (int y = 6; y <= 17; y++) {
            int r = y < 10 ? y - 3 : Math.max(3, 16 - y);
            for (int a = -r; a <= r; a++)
                for (int b = -r; b <= r; b++) {
                    int q = a * a + b * b;
                    if (q > r * r + r || q < (r - 1) * (r - 1)) continue;
                    String material =
                            y == 7 || y == 11 || y == 17 ? RUST : y % 4 == 0 ? WARM : IRON;
                    at(x + a, y, z + b, material);
                }
        }
        disk(x, 6, z, 3, WARM);
        disk(x, 5, z, 2, HEAT);
    }

    private void tray(int x, int z, int s) {
        int n = rng.nextInt(2, 5);
        box(x, 1, z, x + Integer.signum(x), 2, z + s * n, SOOT);
        box(x, 3, z, x + Integer.signum(x), 3, z + s * n, RUST);
        at(x, 2, z, WARM);
    }

    private void crucible(int x, int z, int height) {
        for (int y = 1; y <= height; y++) {
            disk(x, y, z, y == 1 || y == height ? 2 : 1, y % 3 == 0 ? RUST : IRON);
            if (y % 3 == 2) for (int s : SIDES) at(x + s, y, z, WARM);
        }
        at(x, height, z, HEAT);
    }

    @Override
    void reinforcement(int s, int b) {
        l.post(s * 21, b * 12);
    }

    @Override
    void service(int s, int b) {
        trail(s * 44, 11 * b, true);
        trail(s * 8, 34 * b, false);
    }
}
