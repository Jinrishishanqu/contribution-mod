package cn.contribution.raid.world;

import static cn.contribution.raid.world.RaidLayout.Kind.*;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/** Modular industrial halls, open streets and separately powered exits. No live redstone clocks. */
final class DepotBuilder {
    private static final String STEEL = "polished_deepslate",
            EDGE = "deepslate_tiles",
            RIB = "smooth_quartz",
            LIGHT = "sea_lantern",
            GLASS = "cyan_stained_glass",
            YELLOW = "yellow_concrete",
            STRIPE = "black_concrete",
            GRILLE = "waxed_copper_grate",
            PIPE = "waxed_cut_copper";
    private final RaidLayout l;
    private final RaidLayout.Theme theme;
    private final String accent, wall;

    DepotBuilder(RaidLayout layout) {
        l = layout;
        theme = l.theme();
        accent = theme.paint;
        wall = theme.wall;
    }

    private void at(int x, int y, int z, String block) {
        l.set(x, y, z, block);
    }

    private void fill(int x, int y, int z, int x2, int y2, int z2, String block) {
        for (int h = y; h <= y2; h++)
            for (int a = x; a <= x2; a++) for (int b = z; b <= z2; b++) at(a, h, b, block);
    }

    private void pillar(int x, int z, int h, String block) {
        fill(x, 1, z, x, h, z, block);
    }

    private void fixture(int x, int y, int z) {
        at(x, y, z, EDGE);
        at(x, y - 1, z, LIGHT);
        at(x, y - 2, z, GRILLE);
    }

    private void lamp(int x, int z, int h) {
        pillar(x, z, h, STEEL);
        at(x, 1, z, accent);
        at(x, h - 1, z, LIGHT);
        at(x, h, z, STRIPE);
    }

    void lobby() {
        for (int x = -16; x <= 16; x++)
            for (int z = -16; z <= 16; z++) {
                int d = Math.max(Math.abs(x), Math.abs(z));
                at(
                        x,
                        0,
                        z,
                        d == 16
                                ? EDGE
                                : d == 14
                                        ? accent
                                        : d == 13
                                                ? STRIPE
                                                : d == 7
                                                        ? wall
                                                        : d == 6
                                                                ? RIB
                                                                : Math.abs(x) == 2
                                                                        ? GRILLE
                                                                        : ((x + z) & 3) == 0
                                                                                ? "smooth_stone"
                                                                                : "polished_andesite");
                if (d == 16) {
                    int along = Math.abs(x) == d ? z : x;
                    pillar(x, z, 2, STEEL);
                    if (along % 4 == 0) lamp(x, z, 5);
                    else at(x, 2, z, GLASS);
                }
            }
        for (int x : new int[] {-12, 12})
            for (int z : new int[] {-11, 0, 11}) {
                pillar(x, z, 8, STEEL);
                at(x, 2, z, PIPE);
                at(x, 7, z, accent);
                fill(x - 1, 8, z - 1, x + 1, 8, z + 1, wall);
            }
        for (int z : new int[] {-11, 0, 11}) {
            fill(-12, 9, z, 12, 9, z, STEEL);
            for (int x : new int[] {-7, -3, 3, 7}) fixture(x, 9, z);
        }
        for (int x : new int[] {-12, 12}) {
            fill(x, 9, -12, x, 9, 12, EDGE);
            fill(x - 1, 10, -12, x + 1, 10, 12, wall);
            for (int z = -10; z <= 10; z += 2) at(x, 9, z, accent);
        }
        // The dispatch booth frames the north side. The three front consoles work without a pack.
        fill(-8, 1, -13, 8, 6, -13, STEEL);
        fill(-7, 2, -12, 7, 5, -12, wall);
        fill(-6, 3, -12, 6, 4, -12, GLASS);
        for (int x = -7; x <= 7; x += 2) at(x, 5, -12, LIGHT);
        for (int i = 0; i < 3; i++) {
            int x = 4 * i - 4;
            fill(x - 1, 1, -8, x + 1, 1, -8, wall);
            fill(x - 1, 1, -10, x + 1, 1, -10, STEEL);
            at(x - 1, 1, -9, STEEL);
            at(x + 1, 1, -9, STEEL);
            at(x, 1, -8, List.of("barrel", "lodestone", "cartography_table").get(i));
            at(x, 2, -10, List.of("chiseled_bookshelf", "emerald_block", "gold_block").get(i));
            l.site(x, -8, DESK, List.of("仓库", "出击调度", "战备商人").get(i), i);
        }
        for (int side : new int[] {-1, 1}) {
            for (int k = 0; k < 3; k++)
                cargo(side * 10, 5 + k * 2, 2 + k % 2, side < 0 ? wall : PIPE);
            tree(side * 12, -6);
            tree(side * 7, 12);
            fill(side * 7, 1, -2, side * 7, 1, 3, "smooth_stone_slab");
            for (int z : new int[] {-3, 4}) lamp(side * 7, z, 4);
        }
        for (int z = 1; z < 11; z += 3) {
            at(-1, 0, z + 1, accent);
            at(0, 0, z, accent);
            at(1, 0, z + 1, accent);
        }
    }

    void field(Random rng) {
        yard(rng);
        shell(0, 0, 12, 10, 9);
        l.zone(0, 0, "中央控制室");
        for (int x : new int[] {-8, 8})
            for (int z : new int[] {-7, 7}) {
                int sign = Integer.signum(x);
                fill(x - 1, 1, z, x + 1, 4, z, wall);
                fill(x - 1, 3, z, x + 1, 3, z, GRILLE);
                at(x, 4, z, LIGHT);
                cache(x - sign * 2, z, 2, "主控柜");
            }
        at(0, 1, 0, "crying_obsidian");
        l.site(0, 0, CORE, "停机核心", 2);
        fill(-2, 8, -2, 2, 8, 2, STEEL);
        for (int sign : new int[] {-1, 1}) {
            fill(sign * 2, 5, -2, sign * 2, 8, 2, GRILLE);
            at(sign * 2, 5, 0, "ochre_froglight");
        }

        for (int side : new int[] {-1, 1}) {
            int x = 33 * side;
            shell(x, 0, 8, 9, 7);
            String name = side < 0 ? "西配电室" : "东配电室";
            l.zone(x, 0, name);
            at(x, 1, 0, "lodestone");
            l.site(x, 0, POWER, name, side < 0 ? 1 : 2);
            for (int a : new int[] {-5, 5})
                for (int b : new int[] {-6, 6}) {
                    pillar(x + a, b, 5, PIPE);
                    at(x + a, 2, b, LIGHT);
                    at(x + a, 4, b, wall);
                    fill(x + a - 1, 5, b, x + a + 1, 5, b, STEEL);
                }
            for (int k = -6; k <= 6; k++)
                at(x + k, 0, 0, (k & 1) == 0 ? "yellow_concrete" : STRIPE);
            cache(x + 4, 4, 1, "备件柜");
            cache(x - 4, -4, 1, "配电箱");
            l.post(x + 2, -3);
            // Overhead copper bus to the main hall.
            for (int u = 12; u <= 33; u++)
                for (int z : new int[] {-2, 2}) at(u * side, 6, z, u % 6 == 0 ? LIGHT : PIPE);
            for (int u : new int[] {16, 22})
                for (int z : new int[] {-3, 3}) pillar(side * u, z, 6, STEEL);
        }

        var rooms = new ArrayList<>(List.of(0, 1, 2, 3, 4, 5));
        Collections.shuffle(rooms, rng);
        for (int z : new int[] {-30, 30}) {
            for (int x : new int[] {-31, 0, 31}) {
                int room = rooms.removeFirst();
                int dz =
                        z
                                + switch (theme) {
                                    case DEPOT -> 0;
                                    case FROST ->
                                            x == 0 ? -2 * Integer.signum(z) : 2 * Integer.signum(z);
                                    case FORGE -> Integer.signum(x) * 2;
                                };
                module(x, dz, room, rng.nextBoolean());
                l.post(x + 2, dz + 2);
            }
        }
        for (int side : new int[] {-1, 1}) {
            for (int b : new int[] {-1, 1}) {
                lamp(17 * side, 17 * b, 5);
                lamp(44 * side, 17 * b, 5);
                for (int k = 0; k < 3; k++) {
                    int x = side * (13 + 3 * k), z = b * (23 + rng.nextInt(8));
                    cargo(x, z, 1 + rng.nextInt(2), rng.nextBoolean() ? PIPE : wall);
                }
                cache(side * 15, b * 34, 0, "运输箱");
                cache(side * RaidLayout.PATROL_X, b * 13, 0, "巡检箱");
                l.post(side * 18, b * 12);
                stack(side * 47, b * 33, 12 + rng.nextInt(7));
                stack(side * 46, b * 39, 9 + rng.nextInt(6));
                for (int k = 0; k < 3; k++) tree(side * (8 + k * 7), b * 48);
            }
        }
        for (int z : new int[] {-16, 16}) {
            for (int x : new int[] {-8, 8}) {
                int z2 = z + rng.nextInt(-1, 2);
                fill(x - 1, 1, z2, x + 1, 1, z2, STEEL);
                at(x, 2, z2, YELLOW);
                at(x - 1, 2, z2, STRIPE);
                at(x + 1, 2, z2, STRIPE);
            }
        }
        new MapFeatures(l, rng).build();
        exit(0, 49, 0, "南门 · 排水口");
        exit(0, -49, 1, "北门 · 货运列车");
        exit(49, 0, 2, "东门 · 升降机");
    }

    private void yard(Random rng) {
        int r = l.radius();
        for (int x = -r; x <= r; x++)
            for (int z = -r; z <= r; z++) {
                int a = Math.abs(x), b = Math.abs(z);
                int rim = Math.max(a, b);
                boolean street = a <= 3 || b <= 3 || a >= 43 || b >= 41 || a == 18 || b == 15;
                String surface = street ? STEEL : theme.ground;
                if (!street && rng.nextInt(21) == 0)
                    surface = theme == RaidLayout.Theme.FROST ? "packed_ice" : wall;
                if ((a == 3 && b % 5 < 3) || (b == 3 && a % 5 < 3)) surface = YELLOW;
                if (a == 2 && z < 0) surface = GRILLE;
                at(x, 0, z, surface);
                if (rim == r) {
                    int span = a == r ? b : a;
                    pillar(x, z, 6, wall);
                    at(x, 1, z, EDGE);
                    at(x, 4, z, accent);
                    at(x, 6, z, STEEL);
                    if (span % 8 == 0) lamp(x, z, 8);
                    else if (span % 8 == 1) at(x, 3, z, LIGHT);
                }
            }
    }

    private void shell(int x, int z, int w, int d, int height) {
        for (int a = -w; a <= w; a++)
            for (int b = -d; b <= d; b++) {
                boolean edge = Math.abs(a) == w || Math.abs(b) == d;
                int span = Math.abs(a) == w ? Math.abs(b) : Math.abs(a);
                at(x + a, 0, z + b, edge ? EDGE : Math.abs(a) == 2 ? GRILLE : "smooth_stone");
                if (edge) {
                    for (int h = 1; h < height; h++) {
                        String face =
                                span % 4 == 0
                                        ? STEEL
                                        : h == 1
                                                ? EDGE
                                                : h == height - 1
                                                        ? accent
                                                        : h >= 3 && h <= 4 ? GLASS : wall;
                        if (span <= 1 && h <= 3) continue;
                        if (span <= 1 && h == 4) face = LIGHT;
                        at(x + a, h, z + b, face);
                    }
                }
                at(
                        x + a,
                        height,
                        z + b,
                        edge ? EDGE : a % 6 == 0 ? "light_blue_stained_glass" : wall);
                if (a % 5 == 0 && b % 5 == 0) at(x + a, height - 1, z + b, LIGHT);
            }
        // Rooftop vents and two parapet bands.
        for (int a : new int[] {-w, w})
            fill(x + a, height + 1, z - d, x + a, height + 1, z + d, STEEL);
        for (int side : new int[] {-1, 1}) {
            int a = x + side * (w - 3);
            fill(a - 1, height + 1, z - 2, a + 1, height + 2, z + 1, STEEL);
            fill(a - 1, height + 2, z - 1, a + 1, height + 2, z, GRILLE);
        }
    }

    private void module(int x, int z, int kind, boolean flip) {
        var title = List.of("宿舍", "检修台", "温室", "压机房", "调度所", "冷却塔").get(kind);
        int side = flip ? -1 : 1;
        l.zone(x, z, title);
        shell(x, z, 9, 8, 6 + kind % 3);
        for (int a : new int[] {-1, 1}) {
            int dx = x + a * 6;
            for (int b : new int[] {-1, 1}) {
                int dz = z + b * 4;
                switch (kind) {
                    case 0 -> {
                        fill(dx - 1, 1, dz, dx + 1, 1, dz, "spruce_planks");
                        at(dx - a, 2, dz, "white_carpet");
                        at(dx, 2, dz, "blue_carpet");
                        at(dx + a, 2, dz, "blue_carpet");
                        fill(dx, 1, dz + b * 2, dx, 3, dz + b * 2, "bookshelf");
                    }
                    case 1 -> {
                        at(dx, 1, dz, "smithing_table");
                        at(dx + 1, 1, dz, "anvil");
                        at(dx - 1, 1, dz, "crafting_table");
                        at(dx, 2, dz, "lantern");
                        at(dx, 1, dz + b, "polished_andesite");
                    }
                    case 2 -> {
                        fill(dx - 1, 1, dz - 1, dx + 1, 1, dz + 1, "moss_block");
                        for (int q = -1; q <= 1; q++)
                            at(dx + q, 2, dz, (q == 0) ? "flowering_azalea" : "azalea");
                        at(dx, 3, dz, "azalea_leaves");
                    }
                    case 3 -> {
                        fill(dx - 1, 1, dz - 1, dx + 1, 2, dz + 1, EDGE);
                        at(dx, 3, dz, PIPE);
                        at(dx, 4, dz, LIGHT);
                        fill(dx - 1, 5, dz - 1, dx + 1, 5, dz + 1, STEEL);
                    }
                    case 4 -> {
                        fill(dx - 1, 1, dz, dx + 1, 1, dz, RIB);
                        at(dx, 2, dz, "black_stained_glass");
                        at(dx, 2, dz + b, "black_concrete");
                        at(dx + a, 1, dz + b, "bookshelf");
                        at(dx, 1, dz - b, "spruce_stairs");
                    }
                    case 5 -> {
                        fill(dx - 1, 1, dz - 1, dx + 1, 3, dz + 1, GLASS);
                        pillar(
                                dx,
                                dz,
                                4,
                                theme == RaidLayout.Theme.FORGE ? "shroomlight" : "packed_ice");
                        at(dx, 4, dz, GRILLE);
                    }
                    default -> throw new IllegalArgumentException();
                }
            }
        }
        cache(x + 3 * side, z + 5, 1, title + "储物柜");
        cache(x - 3 * side, z - 5, 0, title + "物资");
        cache(x + 7 * side, z - 2, 1, title + "工具箱");
        for (int a = -1; a <= 1; a++) {
            at(x + a, 1, z + 8 * side, "spruce_planks");
            at(x + a, 2, z + 8 * side, "spruce_planks");
            l.site(x + a, z + 8 * side, SHUTTER, "临时封板", 0);
        }
    }

    private void stack(int x, int z, int h) {
        for (int i = 1; i <= h; i++) {
            String m = i % 6 <= 1 ? RIB : i == h ? EDGE : accent;
            fill(x - 1, i, z - 1, x + 1, i, z + 1, m);
        }
        at(x, h, z, LIGHT);
    }

    private void cargo(int x, int z, int h, String material) {
        fill(x - 1, 1, z - 1, x + 1, h, z + 1, material);
        at(x, h, z, GRILLE);
    }

    private void tree(int x, int z) {
        String leaves =
                theme == RaidLayout.Theme.FROST
                        ? "snow_block"
                        : theme == RaidLayout.Theme.FORGE ? "nether_wart_block" : "azalea_leaves";
        fill(x - 2, 4, z - 1, x + 2, 5, z + 1, leaves);
        fill(x - 1, 4, z - 2, x + 1, 5, z + 2, leaves);
        fill(x - 1, 6, z - 1, x + 1, 6, z + 1, leaves);
        pillar(x, z, 4, "stripped_spruce_log");
    }

    private void cache(int x, int z, int value, String name) {
        at(x, 1, z, "barrel");
        at(x, 0, z, value == 2 ? "gold_block" : value == 1 ? YELLOW : "white_concrete");
        l.site(x, z, CACHE, name, value);
    }

    private void exit(int x, int z, int value, String name) {
        for (int a = -2; a <= 2; a++)
            for (int b = -2; b <= 2; b++) {
                boolean rim = Math.abs(a) == 2 || Math.abs(b) == 2;
                at(
                        x + a,
                        0,
                        z + b,
                        rim ? (value == 0 ? "lime_concrete" : accent) : "emerald_block");
                if (Math.abs(a) == 2 && Math.abs(b) == 2) lamp(x + a, z + b, 5);
            }
        fill(x - 2, 6, z - 2, x + 2, 6, z + 2, GLASS);
        fill(x - 1, 6, z - 1, x + 1, 6, z + 1, "verdant_froglight");
        l.site(x, z, EXIT, name, value);
    }
}
