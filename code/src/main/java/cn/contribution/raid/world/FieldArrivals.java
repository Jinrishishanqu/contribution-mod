package cn.contribution.raid.world;

import cn.contribution.raid.world.RaidLayout.CacheRole;
import cn.contribution.raid.world.RaidLayout.Spot;

import java.util.Random;

/** The safe first approach teaches one feature of the district, with a second optional stop. */
final class FieldArrivals extends MapBrush {
    private record Pair(int ax, int az, int bx, int bz) {}

    private int x, z, dx, dz;

    FieldArrivals(RaidLayout l, Random rng) {
        super(l, rng);
    }

    void build(Spot p, int index) {
        x = p.x();
        z = p.z();
        dx = x > 0 ? -1 : 1;
        dz = z > 0 ? -1 : 1;
        int v = index % 3 - 1;
        var stops =
                switch (theme) {
                    case DEPOT -> new Pair(11 + v, 9, 18, 15 - v);
                    case FROST -> new Pair(5 + v, 12, 18, 11 - v);
                    case FORGE -> new Pair(9 + v, 6, 9, 18 - v);
                    case GROVE -> new Pair(9 + v, 9, 18, 18 - v);
                    case DUNE -> new Pair(7 + v, 10, 19, 9 - v);
                    case REEF -> new Pair(12 + v, 6, 7, 18 - v);
                    case BLOOM -> new Pair(6 + v, 8, 17, 13 - v);
                    case ARCHIVE -> new Pair(8 + v, 10, 19, 10 - v);
                };
        int a = stops.ax(), b = stops.az(), c = stops.bx(), d = stops.bz();
        switch (theme) {
            case DEPOT -> {
                fill(5, 0, b, 21, 0, b, "yellow_terracotta");
                for (int n = 7; n < 20; n++) {
                    if (n >= 13 && n <= 15) continue;
                    fill(n, 1, 12, n, 3, 13, n % 5 == 0 ? "iron_block" : "red_terracotta");
                }
                post(13, 12, 5);
            }
            case FROST -> {
                fill(3, 0, 6, 7, 0, 19, WOOD);
                fill(8, 0, 7, 16, 0, 17, "blue_ice");
                for (int s : SIDES) {
                    post(8, 12 + 5 * s, 4);
                    post(16, 12 + 5 * s, 4);
                }
                fill(11, 1, 8, 13, 3, 11, "packed_ice");
            }
            case FORGE -> {
                for (int s : SIDES) {
                    fill(11 + 3 * s, 1, 10, 11 + 6 * s, 6, 12, theme.wall);
                    fill(11 + 3 * s, 4, 10, 11 + 3 * s, 4, 12, WARM);
                }
                fill(8, 6, 10, 14, 6, 12, "waxed_copper_grate");
                fill(10, 0, 7, 12, 0, 15, "yellow_concrete");
            }
            case GROVE -> {
                bridge(x + 13 * dx, z + 13 * dz, true, 8, "jungle_planks", "jungle_fence_ew");
                for (int s : SIDES) {
                    post(13 + 5 * s, 16, 8);
                    disk(x + (13 + 5 * s) * dx, 9, z + 16 * dz, 3, "jungle_leaves");
                    fill(13 + 5 * s, 4, 13, 13 + 5 * s, 4, 16, "jungle_log");
                }
            }
            case DUNE -> {
                for (int i = 0; i < 4; i++) {
                    fill(11 + i, 1, 4, 11 + i, 6 - i, 12, "cut_sandstone");
                    fill(11 + i, 1, 16, 11 + i, 6 - i, 19, "red_sandstone");
                }
                fill(11, 5, 12, 11, 6, 16, "chiseled_sandstone");
                fill(11, 5, 14, 11, 5, 14, WARM);
            }
            case REEF -> {
                for (int i = -7; i <= 7; i++)
                    for (int k = -7; k <= 7; k++) {
                        int d2 = i * i + k * k;
                        if (d2 >= 23 && d2 <= 49)
                            fill(12 + i, 0, 12 + k, 12 + i, 0, 12 + k, "cyan_stained_glass");
                        if (d2 >= 12 && d2 <= 20 && Math.abs(i) > 1 && k != 0)
                            fill(12 + i, 1, 12 + k, 12 + i, 3, 12 + k, "dark_prismarine");
                    }
                post(15, 12, 6);
            }
            case BLOOM -> {
                for (int i : new int[] {4, 9, 14, 19}) {
                    for (int k : new int[] {5, 16}) post(i, k, 5);
                    fill(i, 4, 5, i, 4, 16, "dark_oak_log");
                    fill(i, 3, 10, i, 3, 10, "lantern@hanging");
                }
                for (int i = 5; i <= 18; i++)
                    fill(i, 5, 6, i, 5, 8, i % 2 == 0 ? "red_wool" : "white_wool");
                fill(10, 1, 9, 13, 3, 10, "cherry_planks");
            }
            case ARCHIVE -> {
                fill(11, 1, 3, 11, 4, 12, "bookshelf");
                fill(15, 1, 9, 15, 4, 17, "bookshelf");
                fill(10, 0, 13, 13, 0, 13, "smooth_quartz");
                fill(13, 0, 8, 13, 0, 13, "smooth_quartz");
                fill(13, 0, 8, 16, 0, 8, "smooth_quartz");
                post(11, 12, 5);
                post(15, 9, 5);
            }
        }
        cache(x + dx * a, z + dz * b, 0, "前哨巡检箱", CacheRole.PATROL);
        cache(x + dx * c, z + dz * d, 0, "前哨运输箱", CacheRole.FIELD_KIT);
    }

    private void post(int i, int k, int h) {
        lamp(x + dx * i, z + dz * k, h, theme.wall);
    }

    private void fill(int i, int y, int k, int a, int h, int b, String block) {
        box(x + dx * i, y, z + dz * k, x + dx * a, h, z + dz * b, block);
    }
}
