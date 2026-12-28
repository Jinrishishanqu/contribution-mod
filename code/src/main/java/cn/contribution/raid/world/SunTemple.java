package cn.contribution.raid.world;

import java.util.Random;

/** A hollow terraced pyramid. The gold centre doors shorten a long approach around the walls. */
final class SunTemple extends ExpeditionBuilder {
    private static final String STONE = "sandstone",
            CUT = "cut_sandstone",
            ORNATE = "chiseled_sandstone",
            CLAY = "orange_terracotta",
            BLUE = "blue_terracotta",
            DARK = "red_sandstone";

    SunTemple(RaidLayout l, Random rng) {
        super(l, rng, "司祭室", "运石场", "驼队营地", "葬船坑", "香料窖", "壁画廊");
    }

    @Override
    String floor(int x, int z) {
        if ((Math.abs(z) <= 1 || Math.abs(x) <= 1) && Math.max(Math.abs(x), Math.abs(z)) < 44)
            return (x + z) % 5 == 0 ? ORNATE : CUT;
        return Math.floorMod((x + z) / 5 + (x - z) / 8, 6) == 2
                ? CUT
                : rng.nextInt(14) == 0 ? "terracotta" : "smooth_sandstone";
    }

    @Override
    void landscape() {
        core("金字塔内殿", 6, 6);
        // Keep a usable roof, four sloping faces and a walkable lower crypt.
        for (int x = -10; x <= 10; x++)
            for (int z = -10; z <= 10; z++) {
                int d = Math.abs(x) + Math.abs(z);
                if (d == 8 || d == 9 || d == 3) at(x, 0, z, d == 8 ? BLUE : CLAY);
            }
        for (int y = 1; y <= 14; y++) {
            int r = 15 - y;
            String id = y % 4 == 1 ? DARK : y % 4 == 0 ? CUT : STONE;
            for (int s : SIDES) {
                box(-r, y, s * r, r, y, s * r, id);
                box(s * r, y, -r, s * r, y, r, id);
                for (int k = -1; k <= 1; k++) {
                    at(s * r, y, k, ORNATE);
                    at(k, y, s * r, ORNATE);
                    if (r > 3 && k != 0) {
                        at(k * 2, y, s * r, y % 3 == 1 ? GOLD : BLUE);
                        at(s * r, y, k * 2, y % 3 == 1 ? GOLD : BLUE);
                    }
                }
            }
        }
        box(-1, 14, -1, 1, 14, 1, GOLD);
        columnCrown();
        for (int s : SIDES) {
            box(11 * s, 1, -1, 14 * s, 4, 1, null);
            box(-1, 1, 11 * s, 1, 4, 14 * s, null);
            for (int k : SIDES) {
                int x = 4 * s, z = 4 * k;
                column(x, z, 10, CUT);
                at(x, 3, z, WARM);
                at(x, 7, z, BLUE);
                at(10 * s, 5, k, WARM);
                at(k, 5, 10 * s, WARM);
                // Recessed niches and stone coffers at the edge of the chamber.
                box(7 * s, 1, 2 * k, 8 * s, 1, 4 * k, BLUE);
                box(7 * s, 2, 2 * k, 8 * s, 2, 4 * k, "cut_sandstone_slab");
                at(8 * s, 2, 4 * k, ORNATE);
                at(7 * s, 2, 4 * k, WARM);
                box(3 * s, 8, 4 * k, 4 * s, 8, 3 * k, ORNATE);
                box(3 * s, 4, 4 * k, 4 * s, 4, 3 * k, BLUE);
                // Statues flank the processional route to the north and south courts.
                guardian(10 * s, 35 * k, k);
                rubble(42 * s, 23 * k, s, k);
                rubble(24 * s, 36 * k, s, k);
                obelisk(24 * s, 13 * k, 9 + rng.nextInt(5));
                obelisk(38 * s, 14 * k, 7 + rng.nextInt(5));
                obelisk(12 * s, 27 * k, 7 + rng.nextInt(4));
                obelisk(10 * s, 44 * k, 10 + rng.nextInt(4));
                dune(45 * s, 31 * k, 3 + rng.nextInt(2));
                dune(21 * s, 43 * k, 2 + rng.nextInt(3));
            }
            // The side switch clears this nine-block door in place.
            int wall = 20 * s;
            box(wall, 1, -10, wall, 5, 10, CUT);
            box(wall, 4, -10, wall, 4, 10, CLAY);
            for (int z = -10; z <= 10; z += 5) {
                at(wall, 5, z, ORNATE);
                at(wall, 6, z, WARM);
            }
            for (int k : SIDES) {
                box(wall - 1, 1, 4 * k, wall + 1, 8, 6 * k, STONE);
                box(wall - 1, 6, 4 * k, wall + 1, 6, 6 * k, CLAY);
                box(wall - 1, 7, 4 * k, wall + 1, 7, 6 * k, BLUE);
                for (int h = 2; h <= 5; h++) at(wall + s, h, 5 * k, h == 3 ? WARM : ORNATE);
                box(wall, 4, k * 2, wall, 5, 3 * k, BLUE);
                at(wall, 6, k * 3, CUT);
                box(wall, 1, k * 9, wall, 4, k * 10, DARK);
            }
            box(wall, 6, -2, wall, 6, 2, CLAY);
            at(wall, 5, 0, GOLD);
            box(wall, 1, -1, wall, 3, 1, GOLD);
            control(s, 22 * s, 3 * s);
            int dz = s * flip * 2;
            power(s, 34 * s, dz);
            for (int a : SIDES) for (int b : SIDES) obelisk(34 * s + 5 * a, dz + 5 * b, 6);
            box(34 * s - 5, 7, dz - 5, 34 * s + 5, 7, dz + 5, CUT);
            box(34 * s - 3, 8, dz - 3, 34 * s + 3, 8, dz + 3, CLAY);
            at(34 * s, 6, dz, LIGHT);
            for (int x : new int[] {-30, 0, 30}) {
                int z = s * (x == 0 ? 34 : 27 + rng.nextInt(-2, 3));
                crypt(x, z, s);
            }
            // Two beams join the flanking terraces. Crooked sandstone ribs cast shadows below.
            int z = s * 19;
            bridge(0, z, true, 19, CUT, CLAY);
            loft(-s * 5, z);
            for (int a : SIDES) {
                box(10 * a, 1, z - 1, 10 * a, 4, z + 1, ORNATE);
                at(10 * a, 3, z, WARM);
                box(16 * a, 1, z + s, 17 * a, 2, z + s, CLAY);
            }
        }
    }

    private void columnCrown() {
        box(0, 9, 0, 0, 16, 0, GOLD);
        at(0, 8, 0, WARM);
        for (int s : SIDES) {
            at(0, 16, s, LIGHT);
            at(s, 16, 0, LIGHT);
        }
        at(0, 17, 0, GOLD);
    }

    private void guardian(int x, int z, int s) {
        box(x - 2, 1, z - 4, x + 2, 1, z + 4, DARK);
        box(x - 1, 2, z - 2, x + 1, 4, z + 2, CUT);
        box(x - 2, 5, z - s, x + 2, 7, z - 3 * s, BLUE);
        box(x - 1, 5, z - s, x + 1, 7, z - 3 * s, STONE);
        box(x - 2, 8, z - s, x + 2, 8, z - 3 * s, CLAY);
        at(x, 8, z - 3 * s, GOLD);
        for (int a : SIDES) {
            box(x + a, 2, z - 2 * s, x + a, 2, z - 4 * s, CUT);
            at(x + a, 6, z - 3 * s, "polished_blackstone");
            at(x + a * 2, 5, z - 3 * s, GOLD);
        }
        at(x, 6, z - 4 * s, ORNATE);
        at(x, 5, z - 4 * s, DARK);
    }

    /** Weathering varies the sightline without moving a key interaction. */
    private void rubble(int x, int z, int a, int b) {
        int longSide = rng.nextInt(2, 5);
        for (int i = 0; i <= longSide; i++) {
            int h = i == 0 ? 4 : i == longSide ? 1 : rng.nextInt(1, 4);
            column(x + a * i, z, h, i == 0 ? DARK : CUT);
            at(x + a * i, h, z, i % 2 == 0 ? ORNATE : STONE);
        }
        column(x, z + b, 2, STONE);
        at(x, 1, z + b * 2, "sandstone_slab");
    }

    private void obelisk(int x, int z, int h) {
        box(x - 1, 1, z - 1, x + 1, 2, z + 1, DARK);
        column(x, z, h, CUT);
        at(x, 3, z, BLUE);
        at(x, h - 2, z, WARM);
        at(x, h - 1, z, ORNATE);
        at(x, h, z, GOLD);
    }

    private void dune(int x, int z, int h) {
        for (int y = 1; y <= h; y++)
            disk(x + flip, y, z, h - y + 1, y % 2 == 1 ? STONE : "smooth_sandstone");
    }

    private void crypt(int x, int z, int s) {
        for (int i = -5; i <= 5; i++)
            for (int k = -5; k <= 5; k++) {
                int d = Math.max(Math.abs(i), Math.abs(k));
                at(x + i, 0, z + k, d == 4 ? CLAY : d == 2 ? BLUE : CUT);
            }
        for (int a : SIDES) {
            int dx = x + 6 * a;
            box(dx, 1, z - 5, dx, 4, z + 5, STONE);
            box(dx, 2, z - 5, dx, 2, z + 5, CLAY);
            for (int b : SIDES) {
                int dz = z + 6 * b;
                box(x - 6, 1, dz, x + 6, 4, dz, CUT);
                box(x - 2, 1, dz, x + 2, 3, dz, null);
                obelisk(x + 4 * a, dz, 6);
                box(x + 4 * a, 1, z + 2 * b, x + 4 * a, 1, z + 4 * b, ORNATE);
                at(x + 4 * a, 2, z + 3 * b, BLUE);
                int sx = x + 6 * a, sz = z + 3 * b;
                box(sx, 2, sz, sx, 3, sz, ORNATE);
                at(sx, 3, sz + b, BLUE);
                at(sx, 3, sz - b, BLUE);
            }
        }
        for (int a : SIDES) box(x + 6 * a, 1, z - 1, x + 6 * a, 3, z + 1, null);
        box(x - 2, 1, z + 6 * s, x + 2, 4, z + 6 * s, ORNATE);
        box(x - 6, 5, z - 6, x + 6, 5, z + 6, CUT);
        for (int a : SIDES) box(x - 1, 5, z + 2 * a, x + 1, 5, z + 3 * a, WARM);
        if (rng.nextBoolean()) {
            box(x - 5, 6, z - 5, x + 5, 6, z + 5, CLAY);
            box(x - 3, 7, z - 3, x + 3, 7, z + 3, CUT);
        }
        String room = district(x, z, 6, s);
        for (int a : SIDES)
            for (int b : SIDES) {
                int u = x + a * 4, v = z + b * 4;
                switch (room) {
                    case "司祭室" -> {
                        box(u, 2, v, u, 3, v, BLUE);
                        at(u, 4, v, GOLD);
                        at(u - a, 1, v, WARM);
                    }
                    case "运石场" -> {
                        box(u, 1, v, u + a, a == b ? 3 : 2, v - b, "smooth_sandstone");
                        at(u + a, 3, v - b, CUT);
                    }
                    case "驼队营地" -> {
                        column(u, v, 4, BEAM);
                        box(u - a, 4, v, u + a, 4, v - b, a > 0 ? "red_wool" : "white_wool");
                        at(u - a, 1, v, "hay_block");
                    }
                    case "葬船坑" -> {
                        box(u, 1, v, u, 1, z + b * 2, "acacia_planks");
                        at(u + a, 2, v, "acacia_log");
                        box(u + a, 1, v, u + a, 1, v - b, "acacia_log");
                        at(u, 2, v, b > 0 ? "acacia_stairs@south" : "acacia_stairs@north");
                    }
                    case "香料窖" -> {
                        at(u, 2, v, "melon");
                        at(u + a, 1, v, "pumpkin");
                        at(u - a, 1, v, "hay_block");
                    }
                    default -> {
                        box(u + a, 1, v, u + a, 4, v - 2 * b, CLAY);
                        at(u + a, 2, v - b, GOLD);
                        at(u + a, 3, v - b, BLUE);
                        at(u + a, 4, v - b, ORNATE);
                    }
                }
            }
    }
}
