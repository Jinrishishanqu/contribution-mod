package cn.contribution.raid;

import cn.contribution.raid.world.RaidLayout;
import cn.contribution.raid.world.RaidLayout.Site;
import cn.contribution.raid.world.RaidLayout.Spot;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Reverse search using only full walkable blocks. Every path works both up and down without a tool.
 */
final class RaidClimbs {
    private static final int[][] STEPS = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

    private record Step(Spot p, int y, Step next) {}

    private static boolean floor(RaidLayout m, Spot p, int y) {
        String material = m.material(p.x(), y, p.z());
        if (material == null
                || m.material(p.x(), y + 1, p.z()) != null
                || m.material(p.x(), y + 2, p.z()) != null) return false;
        return y == 0
                || switch (material) {
                    case "jungle_planks",
                            "sea_lantern",
                            "waxed_copper_grate",
                            "dark_oak_planks",
                            "cherry_planks" ->
                            true;
                    case "red_wool" -> true;
                    default -> false;
                };
    }

    static Map<Spot, List<Spot>> paths(RaidLayout map, Site site) {
        int top = site.height() - 1;
        if (top != 5 || !"barrel".equals(map.material(site.at().x(), site.height(), site.at().z())))
            throw new AssertionError("Upper survey container " + site);
        var seen = new java.util.HashSet<Integer>();
        var legs = new LinkedHashMap<Spot, List<Spot>>();
        var q = new ArrayDeque<Step>();
        for (var d : STEPS) {
            var p = site.at().plus(d[0], d[1]);
            if (floor(map, p, top)) q.add(new Step(p, top, null));
        }
        while (!q.isEmpty()) {
            var u = q.remove();
            if (!seen.add(map.offset(u.p.x(), u.y, u.p.z()))) continue;
            if (u.y == 0) {
                var path = new ArrayList<Spot>();
                for (var v = u; v != null; v = v.next) path.add(v.p);
                legs.put(u.p, path);
                continue;
            }
            for (var d : STEPS) {
                Spot p = u.p.plus(d[0], d[1]);
                if (Math.abs(p.x()) >= map.radiusX()
                        || Math.abs(p.z()) >= map.radiusZ()
                        || p.distance(site.at().x(), site.at().z()) > 18) continue;
                for (int y = Math.max(0, u.y - 1); y <= Math.min(top, u.y + 1); y++) {
                    if (!floor(map, p, y)) continue;
                    Spot low = u.y < y ? u.p : p;
                    if (y != u.y && map.material(low.x(), Math.min(u.y, y) + 3, low.z()) != null)
                        continue;
                    q.add(new Step(p, y, u));
                }
            }
        }
        if (legs.isEmpty())
            throw new AssertionError(
                    "No walkable stair " + map.theme() + " " + map.seed() + " " + site);
        return legs;
    }

    static void districts(RaidLayout m) {
        int[] expected =
                switch (m.theme()) {
                    case DEPOT -> new int[] {3, 4};
                    case FROST, ARCHIVE -> new int[] {4, 6};
                    case FORGE -> new int[] {5, 6};
                    case GROVE, BLOOM -> new int[] {6, 8};
                    case DUNE -> new int[] {6, 7};
                    case REEF -> new int[] {8, 8};
                };
        var endpoints = new java.util.HashSet<Spot>();
        for (var road : m.streets()) {
            endpoints.add(road.from());
            endpoints.add(road.to());
            for (int i = 0; i <= road.length(); i++) {
                Spot p = road.along(i);
                if (m.theme() == RaidLayout.Theme.GROVE && !floor(m, p, 5))
                    throw new AssertionError("Broken canopy at " + p);
                if (m.theme() == RaidLayout.Theme.BLOOM) {
                    for (int s : new int[] {-1, 1}) {
                        var b = p.plus(0, 5 * s);
                        // At each shop skirt the eave on the outer balcony.
                        int edge = Math.min(i, road.length() - i);
                        if (edge <= 9) b = p.plus(0, 7 * s);
                        if (edge == 9
                                && (!floor(m, p.plus(0, 6 * s), 5)
                                        || !floor(m, p.plus(0, 5 * s), 5)))
                            throw new AssertionError("Balcony corner " + p);
                        if (!floor(m, b, 5)) throw new AssertionError("Broken balcony at " + b);
                    }
                }
            }
        }
        if (m.streets().size() != expected[0]
                || endpoints.size() != expected[1]
                || !m.outposts().stream()
                        .map(RaidLayout.Sector::at)
                        .toList()
                        .containsAll(endpoints))
            throw new AssertionError("Unlinked outpost " + m.theme());
        if (m.theme() == RaidLayout.Theme.ARCHIVE) {
            if (m.folds().size() != 6) throw new AssertionError("Archive folds");
            m.folds()
                    .forEach(
                            (p, q) -> {
                                if (!p.equals(m.folds().get(q))
                                        || p.z() * q.z() >= 0
                                        || !floor(m, p, 0)
                                        || !"purpur_block".equals(m.material(p.x(), 0, p.z())))
                                    throw new AssertionError("Broken fold " + p);
                            });
        } else if (!m.folds().isEmpty()) throw new AssertionError("Unexpected fold");
        if (m.theme() == RaidLayout.Theme.DUNE) {
            for (int side : new int[] {-1, 1})
                if (m.seals().stream().noneMatch(p -> p.x() * side > 0))
                    throw new AssertionError("Missing outer seals");
            for (var p : m.seals())
                for (int h = 1; h <= 3; h++)
                    if (!"gold_block".equals(m.material(p.x(), h, p.z())))
                        throw new AssertionError(p);
        } else if (!m.seals().isEmpty()) throw new AssertionError("Unexpected seal");
    }

    private RaidClimbs() {}
}
