package cn.contribution.raid.world;

import cn.contribution.raid.world.RaidLayout.Kind;

import java.util.Random;

/**
 * Each district keeps the same free exit but changes sight lines, shortcuts and working machinery.
 */
final class MapFeatures {
    private static final String FRAME = "polished_deepslate",
            LIGHT = "sea_lantern",
            IRON = "iron_block",
            MESH = "waxed_copper_grate",
            PIPE = "waxed_cut_copper",
            ICE = "blue_ice",
            SNOW = "snow_block",
            STRUT = "polished_blackstone_bricks";
    private final RaidLayout map;
    private final Random rng;

    MapFeatures(RaidLayout map, Random rng) {
        this.map = map;
        this.rng = rng;
    }

    private void at(int x, int y, int z, String block) {
        map.set(x, y, z, block);
    }

    private void bar(int x, int y, int z, int x2, int y2, int z2, String block) {
        for (int h = Math.min(y, y2); h <= Math.max(y, y2); h++)
            for (int i = Math.min(x, x2); i <= Math.max(x, x2); i++)
                for (int k = Math.min(z, z2); k <= Math.max(z, z2); k++) at(i, h, k, block);
    }

    void build() {
        for (int side : new int[] {-1, 1}) {
            switch (map.theme()) {
                case DEPOT -> gantry(side);
                case FROST -> breakwater(side);
                case FORGE -> foundry(side);
            }
            // Upper walkway overlooking the junction. Full-block stairs stay safe without updates.
            walkway(side);
            int x = 19 * side, z = -10 * side;
            at(x, 0, z, "emerald_block");
            at(x, 1, z, "target");
            map.site(x, z, Kind.CONTROL, (side < 0 ? "西侧" : "东侧") + map.theme().control(), side);
        }
    }

    private void walkway(int s) {
        int x = s * 14;
        String edge = map.theme() == RaidLayout.Theme.FROST ? "prismarine_bricks" : FRAME;
        for (int z = -17; z <= 17; z++) {
            int h = Math.min(5, 18 - Math.abs(z));
            bar(x, h, z, x + s, h, z, h == 5 ? (z % 4 == 0 ? LIGHT : MESH) : edge);
            if (h == 5 && Math.abs(z) % 6 == 0) {
                bar(x, 1, z, x, 4, z, edge);
                at(x, 3, z, map.theme().paint);
            }
            if (Math.abs(z) <= 11 && Math.abs(z) >= 4) at(x + s, h + 1, z, map.theme().paint);
        }
        // A cache overlooking the power station. The access route is optional.
        at(x, 6, s * 6, "barrel");
        map.site(x, s * 6, Kind.LOFT, "高架储物箱", 1);
    }

    private void gantry(int s) {
        int x = s * 20;
        int craneZ = rng.nextBoolean() ? 8 : -8;
        for (int z : new int[] {-17, 17}) {
            bar(x - 1, 1, z, x + 1, 11, z, FRAME);
            for (int h = 1; h < 12; h++)
                at(x, h, z, h % 3 == 0 ? "black_concrete" : "yellow_concrete");
            bar(x - 1, 10, z - 1, x + 1, 10, z + 1, PIPE);
        }
        bar(x, 11, -17, x, 11, 17, "yellow_concrete");
        bar(x, 12, -17, x, 12, 17, FRAME);
        bar(x - s * 3, 12, craneZ, x + s * 3, 13, craneZ, "yellow_concrete");
        bar(x - s, 8, craneZ, x - s, 11, craneZ, FRAME);
        bar(x - s * 2, 6, craneZ - 1, x, 7, craneZ + 1, "orange_concrete");
        bar(x - s * 2, 6, craneZ, x, 6, craneZ, FRAME);
        for (int z = -19; z <= 19; z++) {
            at(s * 18, 0, z, z % 3 == 0 ? "yellow_concrete" : "gray_concrete");
            for (int k : new int[] {17, 19}) at(s * k, 0, z, MESH);
        }
        for (int b : new int[] {-1, 1}) {
            int z = b * 43;
            bar(s * 29, 1, z, s * 31, 2, z, PIPE);
            bar(s * 30, 1, z, s * 30, 3, z, MESH);
            bar(s * 20, 1, z, s * 22, 1, z, "brown_terracotta");
            at(s * 21, 2, z, "hay_block");
        }
    }

    private void breakwater(int s) {
        for (int z = -20; z <= 20; z++) {
            for (int x = 17; x <= 22; x++)
                at(
                        s * x,
                        0,
                        z,
                        Math.abs(z) % 6 == 0 ? MESH : (x == 17 || x == 22 ? "packed_ice" : ICE));
        }
        // Staggered ribs and frozen freight form cover along both sides of the harbour.
        for (int z : new int[] {-17, -6, 6, 17}) {
            int h = rng.nextInt(6, 9);
            for (int x : new int[] {17, 22}) {
                bar(s * x, 1, z, s * x, h, z, "prismarine_bricks");
                at(s * x, 3, z, LIGHT);
                at(s * x, 4, z, ICE);
            }
            bar(s * 17, h, z, s * 22, h + 1, z, SNOW);
            bar(s * 18, h, z, s * 21, h, z, "cyan_stained_glass");
            at(s * 19, h - 1, z, LIGHT);
        }
        for (int b : new int[] {-1, 1}) {
            for (int i = 0; i < 5; i++) {
                int x = s * (11 + 6 * i),
                        z = b * (43 + rng.nextInt(3)),
                        height = 2 + rng.nextInt(4);
                bar(x - 1, 1, z - 1, x + 1, 1, z + 1, SNOW);
                bar(x, 1, z, x, height, z, "packed_ice");
                bar(x + s, 1, z - b, x + s, Math.max(1, height - 1), z - b, ICE);
            }
            int z = b * 14;
            bar(4 * s, 0, z - 1, 12 * s, 0, z + 1, ICE);
        }
        // The central entrance gains a sheltered approach.
        bar(1, 5, s * 11, -1, 5, s * 21, "light_blue_stained_glass");
        for (int z : new int[] {12, 20})
            for (int x : new int[] {-2, 2}) {
                bar(x, 1, s * z, x, 5, s * z, IRON);
                at(x, 4, s * z, LIGHT);
            }
    }

    private void foundry(int s) {
        for (int b : new int[] {-1, 1}) {
            int x = 21 * s, z = b * 14;
            // Kilns facing the central hall. Glass keeps the glow without ticking fluids.
            bar(x - 1, 1, z - 1, x + 1, 9, z + 1, STRUT);
            bar(x - s, 2, z - 1, x - s, 7, z + 1, "orange_stained_glass");
            bar(x, 2, z - 1, x, 7, z + 1, "shroomlight");
            bar(x - 2, 8, z - 2, x + 2, 8, z + 2, FRAME);
            bar(x, 10, z, x, rng.nextInt(12, 18), z, "polished_basalt");
            bar(x, 6, z, 31 * s, 6, z, PIPE);
            bar(31 * s, 6, z, 31 * s, 6, 20 * b, PIPE);
            for (int k = 0; k < 5; k++) {
                at((17 + k) * s, 0, b * 6, "magma_block");
                at((17 + k) * s, 0, b * 7, "magma_block");
                at((17 + k) * s, 0, b * 8, "yellow_concrete");
            }
            for (int d = 12; d <= 20; d++)
                for (int w = -1; w <= 1; w++) {
                    int a = (6 + w) * s;
                    at(a, 0, b * d, w == 0 ? "magma_block" : STRUT);
                }
            bar(6 * s, 4, 12 * b, 6 * s, 4, 20 * b, PIPE);
            for (int k : new int[] {12, 20}) bar(6 * s, 1, k * b, 6 * s, 4, k * b, STRUT);
        }
        for (int z : new int[] {-16, 16}) {
            int x = s * 35;
            bar(x - 1, 1, z - 1, x + 1, 2, z + 1, "polished_basalt");
            bar(x, 3, z - 1, x, 3, z + 1, "magma_block");
            bar(x, 4, z, x, 8, z, STRUT);
            at(x, 7, z, "shroomlight");
        }
    }
}
