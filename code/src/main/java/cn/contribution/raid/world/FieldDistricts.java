package cn.contribution.raid.world;

import cn.contribution.raid.world.RaidLayout.Link;
import cn.contribution.raid.world.RaidLayout.Spot;
import cn.contribution.raid.world.RaidLayout.Theme;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/** Reserve complete streets before scatter. The lines connect actual loot rooms at both ends. */
final class FieldDistricts extends MapBrush {
    private final Set<Spot> anchors = new LinkedHashSet<>();
    private final List<Link> roads = new ArrayList<>();
    private final int xShift, zShift;

    FieldDistricts(RaidLayout layout) {
        super(layout, new Random(layout.seed() ^ 0x7e513b491e7L));
        xShift = rng.nextInt(-2, 3);
        zShift = rng.nextInt(-2, 3);
        switch (theme) {
            case DEPOT -> {
                line(p(-94, 59), p(-34, 59), p(24, 59), p(77, 59));
            }
            case FROST -> {
                line(p(-95, -86), p(-95, 9), p(-95, 88));
                line(p(79, -80), p(79, 23), p(79, 96));
            }
            case FORGE -> {
                line(p(-98, 54), p(-42, 54), p(-42, 116), p(31, 116), p(31, 21), p(92, 21));
            }
            case GROVE -> {
                line(p(-79, -96), p(8, -96), p(94, -96), p(94, -5));
                line(p(-81, 6), p(-81, 96), p(-12, 96), p(69, 96));
            }
            case DUNE -> {
                line(
                        p(-75, 123),
                        p(-75, 28),
                        p(-75, -65),
                        p(-3, -65),
                        p(74, -65),
                        p(74, 31),
                        p(74, 129));
            }
            case REEF -> {
                line(
                        p(-71, -71),
                        p(0, -71),
                        p(71, -71),
                        p(71, 0),
                        p(71, 71),
                        p(0, 71),
                        p(-71, 71),
                        p(-71, 0),
                        p(-71, -71));
            }
            case BLOOM -> {
                line(p(-60, -81), p(-24, -81), p(12, -81), p(48, -81));
                line(p(-66, 80), p(-30, 80), p(6, 80), p(42, 80));
            }
            case ARCHIVE -> {
                line(p(-91, -75), p(-29, -75), p(30, -75));
                line(p(-26, 86), p(38, 86), p(96, 86));
            }
        }
    }

    private Spot p(int x, int z) {
        return new Spot(x + xShift, z + zShift);
    }

    private void line(Spot... points) {
        for (int i = 0; i < points.length; i++) {
            anchors.add(points[i]);
            if (i > 0) roads.add(new Link(points[i - 1], points[i]));
        }
    }

    void reserve(PlotGrid grid, List<Spot> towns, List<Spot> centers) {
        for (var p : anchors) {
            if (!grid.clear(p.x(), p.z(), 11, 11))
                throw new IllegalStateException(
                        "District overlaps reserved site: " + theme + " " + p);
            grid.claim(p, 11);
            towns.add(p);
            centers.add(p);
        }
        for (var road : roads) {
            var a = road.from();
            var b = road.to();
            grid.claim(
                    Math.min(a.x(), b.x()) - 6,
                    Math.min(a.z(), b.z()) - 6,
                    Math.max(a.x(), b.x()) + 6,
                    Math.max(a.z(), b.z()) + 6);
            l.connect(road);
        }
    }

    void build() {
        for (var road : roads) {
            int phase = rng.nextInt(8);
            for (int i = 11; i <= road.length() - 11; i++) {
                var p = road.along(i);
                int edge = Math.min(i, road.length() - i);
                switch (theme) {
                    case DEPOT -> freight(p, i + phase, edge);
                    case FROST -> ferry(p, i + phase);
                    case FORGE -> duct(p, road.horizontal(), i, edge);
                    case GROVE -> walk(p, road.horizontal(), i);
                    case DUNE -> wall(p, road.horizontal(), i, edge, phase);
                    case REEF -> channel(p, road.horizontal(), i, edge, phase);
                    case BLOOM -> arcade(p, i);
                    case ARCHIVE -> stacks(p, i, edge, phase);
                }
            }
        }
        if (theme == Theme.ARCHIVE) {
            // Each volume has a reciprocal shelf on the other side of the central library.
            var a = List.copyOf(anchors);
            int turn = rng.nextInt(3);
            for (int i = 0; i < 3; i++) {
                var north = a.get(i);
                var south = a.get(3 + (i + turn) % 3);
                l.fold(north, south);
                for (var end : List.of(north, south)) {
                    disk(end.x(), 0, end.z(), 2, "smooth_quartz");
                    at(end.x(), 0, end.z(), "purpur_block");
                }
            }
        }
    }

    private void freight(Spot p, int i, int edge) {
        int x = p.x(), z = p.z();
        for (int s : SIDES) {
            at(x, 0, z + s, "iron_block");
            at(x, 0, z + 4 * s, "yellow_terracotta");
        }
        at(x, 0, z, "yellow_terracotta");
        if (edge < 13 || i % 13 < 4) return;
        int side = (i / 13) % 2 == 0 ? 1 : -1;
        box(x, 1, z + side * 2, x, 3, z + side * 3, i % 13 == 4 ? "iron_block" : "red_terracotta");
        at(x, 4, z + side * 2, "smooth_stone_slab");
        if (i % 13 == 8) at(x, 2, z + side * 2, LIGHT);
    }

    private void ferry(Spot p, int i) {
        int x = p.x(), z = p.z();
        box(x - 2, 0, z, x + 2, 0, z, "blue_ice");
        for (int s : SIDES) {
            box(x + 3 * s, 0, z, x + 5 * s, 0, z, WOOD);
            if (i % 13 == 0) lamp(x + 5 * s, z, 5, BEAM);
            if ((i / 13 % 2 == 0) == (s > 0)) {
                if (i % 13 < 9) {
                    column(x + 5 * s, z, 4, BEAM);
                    box(x + 3 * s, 5, z, x + 5 * s, 5, z, "snow_block");
                    if (i % 13 == 4) at(x + 5 * s, 2, z, WARM);
                }
            }
        }
        if (i % 19 < 5) column(x + (i / 19 % 2 == 0 ? -2 : 2), z, 3, "packed_ice");
    }

    // The top is a second traversal, the inside has only intermittent side openings.
    private void duct(Spot p, boolean ew, int i, int edge) {
        int h = Math.min(5, edge - 10);
        for (int k = -2; k <= 2; k++) {
            int x = p.x() + (ew ? 0 : k), z = p.z() + (ew ? k : 0);
            if (Math.abs(k) < 2) {
                at(x, h, z, k == 0 && i % 5 == 0 ? LIGHT : "waxed_copper_grate");
                at(x, 0, z, "polished_basalt");
            } else if (h == 5 && i % 19 >= 5) {
                column(x, z, 5, "polished_blackstone_bricks");
                at(x, 3, z, i % 19 == 5 ? WARM : "waxed_cut_copper");
                at(x, 6, z, "polished_blackstone_slab");
            }
        }
    }

    private void walk(Spot p, boolean ew, int i) {
        int x = p.x(), z = p.z();
        for (int k = -1; k <= 1; k++) {
            int a = x + (ew ? 0 : k), b = z + (ew ? k : 0);
            at(a, 5, b, k == 0 && i % 7 == 0 ? LIGHT : "jungle_planks");
            if (k != 0 && i % 13 > 2) at(a, 6, b, ew ? "jungle_fence_ew" : "jungle_fence_ns");
        }
        if (i % 13 == 0) {
            int side = i % 26 == 0 ? 1 : -1;
            int a = x + (ew ? 0 : 3 * side), b = z + (ew ? 3 * side : 0);
            column(a, b, 10, "jungle_log");
            box(a, 4, b, x, 4, z, "jungle_log");
            disk(a, 11, b, 3, "jungle_leaves");
            disk(a, 12, b, 2, "flowering_azalea_leaves");
            at(a, 8, b, WARM);
        }
    }

    // A straight covered passage through the necropolis. Cross via arches or open the gold seals.
    private void wall(Spot p, boolean ew, int i, int edge, int phase) {
        int n = Math.floorMod(i + phase, 32);
        if (edge < 14) return;
        boolean arch = n < 5;
        boolean seal = n >= 17 && n <= 19;
        for (int k = -3; k <= 3; k++) {
            int x = p.x() + (ew ? 0 : k), z = p.z() + (ew ? k : 0);
            int d = Math.abs(k);
            if (!arch && d == 2) {
                column(x, z, 6, "cut_sandstone");
                if (seal) {
                    box(x, 1, z, x, 3, z, GOLD);
                    l.seal(new Spot(x, z));
                }
                if (n == 5 || n == 31) at(x, 3, z, WARM);
            }
            if (d == 3 && !arch && !seal) column(x, z, 2, "red_sandstone");
            if (d <= 2) at(x, 6, z, n == 2 && k == 0 ? WARM : "smooth_sandstone");
            if (d <= 1) at(x, 7, z, "cut_sandstone");
            if (d == 0) at(x, 0, z, "orange_terracotta");
        }
    }

    private void channel(Spot p, boolean ew, int i, int edge, int phase) {
        int n = (i + phase) % 17;
        for (int k = -4; k <= 4; k++) {
            int x = p.x() + (ew ? 0 : k), z = p.z() + (ew ? k : 0);
            if (Math.abs(k) <= 2) at(x, 0, z, "cyan_stained_glass");
            if (edge < 14) continue;
            if (n < 3 && Math.abs(k) <= 3) {
                at(x, 6 - Math.abs(k) / 2, z, "prismarine_bricks");
                if (Math.abs(k) == 3) column(x, z, 5, "dark_prismarine");
                if (n == 1 && k == 0) at(x, 5, z, LIGHT);
            }
            if (n >= 7 && n <= 11 && k == ((i + phase) / 17 % 2 == 0 ? 2 : -2))
                column(x, z, 3, "prismarine");
        }
    }

    private void arcade(Spot p, int i) {
        int x = p.x(), z = p.z();
        box(x, 0, z - 4, x, 0, z + 4, "stone_bricks");
        for (int s : SIDES) {
            int b = z + 4 * s;
            if (i % 6 == 0) column(x, b, 4, "dark_oak_log");
            box(x, 5, b, x, 5, z + 6 * s, i % 3 == 0 ? "red_wool" : "cherry_planks");
            if (i % 6 == 3) at(x, 4, b, "lantern@hanging");
        }
    }

    private void stacks(Spot p, int i, int edge, int phase) {
        int x = p.x(), z = p.z(), n = (i + phase) % 12;
        if (edge < 13) return;
        int side = (i + phase) / 12 % 2 == 0 ? -1 : 1;
        for (int k = -4; k <= 4; k++) {
            if (n < 2 && k * side >= -1) column(x, z + k, 4, "bookshelf");
            if (n == 0 && k * side == -1) at(x, 3, z + k, LIGHT);
            if (k * side == -3) at(x, 0, z + k, "smooth_quartz");
        }
    }
}
