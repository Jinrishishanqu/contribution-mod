package cn.contribution.raid.world;

import java.util.Random;

/** Dry glass locks and static reefs avoid fluid updates in a void world. */
final class TidePalace extends ExpeditionBuilder {
    private static final String GLASS = "light_blue_stained_glass",
            STONE = "prismarine_bricks",
            RIB = "dark_prismarine",
            PEARL = "smooth_quartz",
            BLUE = "cyan_stained_glass";
    private static final String[] CORAL = {
        "pink_wool", "magenta_wool", "purple_wool", "orange_wool", "red_wool"
    };

    TidePalace(RaidLayout l, Random rng) {
        super(l, rng, "星砂礁", "汇流塔", "沉船馆", "珍珠场", "听潮室", "引水闸");
    }

    @Override
    boolean airy() {
        return true;
    }

    @Override
    String floor(int x, int z) {
        int d = x * x + z * z;
        if (channel(d)) return BLUE;
        if ((d >= 21 * 21 && d < 22 * 22) || (d > 38 * 38 && d <= 39 * 39)) return PEARL;
        return Math.abs(x) % 10 == 0 || Math.abs(z) % 10 == 0
                ? RIB
                : rng.nextInt(5) == 0 ? "prismarine" : STONE;
    }

    private static boolean channel(int d) {
        return d >= 15 * 15 && d <= 19 * 19 || d >= 34 * 34 && d <= 37 * 37;
    }

    @Override
    void landscape() {
        // Offset the inner and outer openings. Going straight across a ring meets a wall.
        for (int x = -22; x <= 22; x++)
            for (int z = -22; z <= 22; z++) {
                int d = x * x + z * z;
                boolean inner = d >= 13 * 13 && d < 15 * 15;
                boolean outer = d >= 20 * 20 && d < 22 * 22;
                if (!inner && !outer) continue;
                int a = Math.abs(x), b = Math.abs(z);
                if (inner && (Math.abs(a - b) <= 2 || b <= 1 && Integer.signum(x) == flip))
                    continue;
                if (outer && (a <= 2 || b <= 2 || a >= 19 && b <= 9)) continue;
                int h = inner ? 4 : 3;
                column(x, z, h, RIB);
                if ((x + z) % 3 != 0) at(x, 2, z, BLUE);
                at(x, h, z, inner ? PEARL : ((a + b) % 6 == 0 ? LIGHT : STONE));
            }
        core("珍珠穹顶", 6, 6);
        dome(0, 0, 12, 5);
        for (int s : SIDES) {
            for (int a : SIDES) {
                coral(7 * s, 3 * a, 4);
                coral(3 * s, 8 * a, 3);
                coral(14 * s, 24 * a, 6 + rng.nextInt(4));
                coral(38 * s, 16 * a, 6 + rng.nextInt(3));
                coral(21 * s, 43 * a, 5 + rng.nextInt(3));
                coral(47 * s, 32 * a, 6 + rng.nextInt(5));
                coral(9 * s, 43 * a, 4);
                // Broken arcades leave regularly spaced crossovers between the two rings.
                for (int i = 0; i < 4; i++) {
                    int x = (8 + 4 * i) * s, z = (int) Math.round(Math.sqrt(24 * 24 - x * x)) * a;
                    if (i == 1 && flip == s) continue;
                    column(x, z, 6, RIB);
                    at(x, 3, z, LIGHT);
                    box(x - 1, 6, z - 1, x + 1, 6, z + 1, PEARL);
                }
                for (int x = 7; x <= 20; x++) {
                    if (flip == s && x >= 10 && x <= 13) continue;
                    int z = (int) Math.round(Math.sqrt(24 * 24 - x * x));
                    int h = 7 + (x % 4 == 2 ? 1 : 0);
                    at(x * s, h, z * a, PEARL);
                    at(x * s, h, z * a + a, PEARL);
                    at(x * s, h + 1, z * a, x % 4 == 2 ? LIGHT : RIB);
                    if (x % 4 != 2) at(x * s, 6, z * a, "prismarine_brick_slab@top");
                }
                garden(29 * s, 16 * a);
                garden(15 * s, 32 * a);
                garden(39 * s, 37 * a);
                dome(30 * s, 29 * a, 7, 4);
                stoa(30 * s, 29 * a, a);
            }
            dome(0, 34 * s, 7, 4);
            stoa(0, 34 * s, s);
            int x = 34 * s;
            power(s, x, 0);
            dome(x, 0, 7, 4);
            control(s, 16 * s, 7 * s);
            int along = 22 * s;
            bridge(along, 0, false, 17, RIB, "dark_prismarine");
            loft(along, -s * 7);
            for (int k : SIDES) {
                column(along, k * 8, 4, PEARL);
                at(along, 2, k * 8, LIGHT);
                ray(s * 32, k * 16, k, 12 + rng.nextInt(3));
            }
        }
    }

    /** Four lantern rays on blue-glass stems, with swept fins and a tapered tail. */
    private void ray(int x, int z, int facing, int height) {
        column(x, z, 3, RIB);
        box(x, 4, z, x, height - 3, z, BLUE);
        at(x, height - 2, z, PEARL);
        for (int i = -5; i <= 5; i++) {
            int a = Math.abs(i);
            int h = height + (a >= 4 ? 1 : 0);
            int front = z + (a / 3 - 1) * facing;
            int back = z + Math.max(0, 4 - a) * facing;
            box(x + i, h, front, x + i, h, back, a == 5 ? PEARL : GLASS);
            at(x + i, h, front, BLUE);
            if (a <= 2) at(x + i, height - 1, z, a == 0 ? LIGHT : PEARL);
            if (a == 1) at(x + i, height, front - facing, LIGHT);
            if (a == 4) at(x + i, height, front, PEARL);
        }
        box(x, height, z + facing * 3, x, height, z + facing * 7, RIB);
        at(x, height + 1, z + facing * 7, PEARL);
        at(x, height + 1, z + facing * 8, BLUE);
    }

    private void dome(int x, int z, int radius, int h) {
        for (int a : SIDES)
            for (int b : SIDES) {
                int d = radius == 12 ? 9 : 5;
                int px = x + d * a, pz = z + d * b;
                column(px, pz, h + 1, RIB);
                at(px, 2, pz, LIGHT);
                at(px, h, pz, PEARL);
            }
        for (int y = 0; y <= radius; y++) {
            int outer = radius * radius + radius - y * y;
            int inner = (radius - 1) * (radius - 1) + radius - (y + 1) * (y + 1);
            for (int i = -radius; i <= radius; i++)
                for (int k = -radius; k <= radius; k++) {
                    int d = i * i + k * k;
                    if (d > outer || d < inner) continue;
                    boolean rib = i == 0 || k == 0 || Math.abs(i) == Math.abs(k);
                    at(
                            x + i,
                            y + h,
                            z + k,
                            y == 0
                                    ? RIB
                                    : rib
                                            ? (y % 4 == 0 ? LIGHT : PEARL)
                                            : y == 2 || y == radius - 2 ? BLUE : GLASS);
                }
        }
        at(x, h + radius, z, LIGHT);
        box(x, h + radius - 3, z, x, h + radius - 1, z, "end_rod");
        at(x, h + radius - 4, z, LIGHT);
        if (radius < 10) {
            disk(x, h + radius + 1, z, 1, PEARL);
            at(x, h + radius + 2, z, LIGHT);
        }
        for (int s : SIDES) {
            int reach = radius == 12 ? 7 : 4;
            for (int i = -reach; i <= reach; i++) {
                int along = (int) Math.round(Math.sqrt(radius * radius - i * i)) * s;
                int y = h - 1 - (Math.abs(i) == reach ? 1 : 0);
                at(x + i, y, z + along, "quartz_slab@top");
                at(x + along, y, z + i, "quartz_slab@top");
            }
        }
    }

    private void stoa(int x, int z, int dir) {
        // Fan out the secondary doors and a closed hatch along the back.
        for (int k : SIDES) {
            box(x + k * 5, 1, z - 4, x + k * 5, 2, z + 4, RIB);
            box(x + k * 5, 1, z - 1, x + k * 5, 2, z + 1, null);
            box(x + 2 * k, 1, z + 5 * dir, x + 4 * k, 3, z + 5 * dir, BLUE);
            at(x + 3 * k, 2, z + 5 * dir, LIGHT);
            box(x + 4 * k, 1, z - 2 * dir, x + 4 * k, 1, z + 2 * dir, PEARL);
            at(x + 4 * k, 1, z, null);
            at(x + 4 * k, 2, z + dir, CORAL[rng.nextInt(CORAL.length)]);
        }
        String room = district(x, z, 5, dir);
        for (int a : SIDES)
            for (int b : SIDES) {
                int u = x + 4 * a, v = z + 3 * b;
                switch (room) {
                    case "星砂礁" -> {
                        at(u, 1, v, "calcite");
                        at(u, 2, v, "amethyst_block");
                        at(u - a, 1, v + b, LIGHT);
                    }
                    case "汇流塔" -> {
                        column(u, v, 5, BLUE);
                        at(u, 3, v, LIGHT);
                        box(u, 4, v, u - a, 4, v, PEARL);
                    }
                    case "沉船馆" -> {
                        column(u, v, 5, "stripped_dark_oak_log");
                        box(u, 4, v, u - 2 * a, 4, v, "dark_oak_planks");
                        at(u - a, 1, v, b > 0 ? "spruce_stairs@south" : "spruce_stairs@north");
                    }
                    case "珍珠场" -> {
                        at(u, 1, v, "purpur_block");
                        at(u, 2, v, PEARL);
                        at(u, 2, v + b, "purpur_slab");
                        at(u, 2, v - b, "purpur_slab");
                    }
                    case "听潮室" -> {
                        at(u, 1, v, "polished_deepslate");
                        box(u, 2, v, u, a == b ? 3 : 4, v, "amethyst_block");
                        at(u, 1, v + b, "polished_blackstone_slab");
                    }
                    default -> {
                        box(u, 1, v, u, 2, v, "oxidized_copper");
                        box(u, 3, v, u - a, 3, v, BLUE);
                        at(u, 4, v, RIB);
                    }
                }
            }
    }

    private void garden(int x, int z) {
        String accent = CORAL[rng.nextInt(CORAL.length)];
        int orient = rng.nextBoolean() ? 1 : -1;
        for (int i = -3; i <= 3; i++) {
            int u = x + i, v = z + orient * (Math.abs(i) / 2);
            int h = rng.nextInt(1, 4);
            column(u, v, h, rng.nextBoolean() ? "prismarine" : RIB);
            if (i % 2 == 0) {
                at(u, h + 1, v, i == 0 ? LIGHT : accent);
                at(u, h + 2, v, i == 0 ? BLUE : "amethyst_block");
            }
            at(u, 1, v - orient, "prismarine_slab");
        }
    }

    private void coral(int x, int z, int h) {
        int pick = rng.nextInt(CORAL.length);
        String base = CORAL[pick], tip = CORAL[(pick + 1) % CORAL.length];
        int turn = rng.nextBoolean() ? 1 : -1;
        column(x, z, h, base);
        at(x, 1, z, RIB);
        at(x, h, z, LIGHT);
        for (int s : SIDES) {
            int branch = Math.max(2, h - (turn == s ? 3 : 2));
            int reach = h >= 5 ? 3 : 2;
            for (int i = 1; i <= reach; i++) {
                int u = x + i * s, v = z + (i == reach ? s * turn : 0);
                int y = branch + i / 2;
                at(u, y, z, base);

                if (i % 2 == 0) at(u, y - 1, z, base);
                at(u, y, v, base);
                if (i == reach || i == 1) {
                    at(u, y + 1, v, tip);
                    if (h > 5 && i == reach) at(u, y + 2, v, tip);
                }
            }
            if (h > 4) {
                at(x, 2, z + s, base);
                at(x, 2, z + 2 * s, base);
                box(x, 3, z + 2 * s, x, 3 + (s == turn ? 2 : 0), z + 2 * s, tip);
                at(x + s, 1, z, "prismarine_brick_slab");
            }
        }
    }

    @Override
    void reinforcement(int s, int b) {
        l.post(s * 16, b * 10);
    }
}
