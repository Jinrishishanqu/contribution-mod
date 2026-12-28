package cn.contribution.raid.world;

import cn.contribution.raid.world.RaidLayout.Kind;

import java.util.Random;

/** Gantry cranes, conveyor belts and raised crossings for the sorting depot. */
final class MapFeatures {
    private static final String FRAME = "polished_deepslate",
            LIGHT = "sea_lantern",
            IRON = "iron_block",
            MESH = "waxed_copper_grate",
            PIPE = "waxed_cut_copper";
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
            gantry(side);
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
        String edge = FRAME;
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
}
