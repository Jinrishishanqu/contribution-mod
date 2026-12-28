package cn.contribution.raid.world;

import static cn.contribution.raid.world.RaidLayout.*;

import java.util.ArrayList;
import java.util.List;

/** Extra fittings go in open yards. Each temporary column has a permanent walk-around. */
final class FieldFixtures {
    private FieldFixtures() {}

    static void place(RaidLayout map) {
        for (var site : map.sites().values()) {
            if (site.kind() != Kind.SHUTTER) continue;
            var p = site.at();
            for (int y = 1; y <= 2; y++) map.set(p.x(), y, p.z(), "mangrove_planks");
        }
        int index = 0;
        var yards = new ArrayList<Spot>();
        for (var sector : map.outposts()) {
            var at = choose(map, sector.at(), index++, 8, 12, 2);
            map.set(at.x(), 1, at.z(), "deepslate_copper_ore");
            map.set(at.x(), 0, at.z(), "waxed_cut_copper");
            map.site(at.x(), at.z(), Kind.SEAM, sector.name() + "矿藏", 0);
            yards.add(sector.at());
        }
        var plan = map.theme().field();
        for (var entry : plan.drops()) {
            yards.add(entry.plus(entry.x() > 0 ? -13 : 13, entry.z() > 0 ? -11 : 11));
        }
        yards.addAll(List.of(plan.west(), plan.east()));
        for (var yard : yards) map.socket(choose(map, yard, index++, 5, 16, 10));
    }

    private static Spot choose(RaidLayout l, Spot centre, int index, int min, int max, int top) {
        int rotation = (int) (l.seed() + index * 3) & 3;
        for (int d = min; d <= max; d++) {
            for (int i = 0; i <= 2 * d; i++) {
                int t = (i + 1) / 2 * ((i & 1) == 0 ? 1 : -1);
                if (Math.abs(t) > d) continue;
                for (int j = 0; j < 4; j++) {
                    var p =
                            switch ((rotation + j) & 3) {
                                case 0 -> centre.plus(d, t);
                                case 1 -> centre.plus(t, -d);
                                case 2 -> centre.plus(-d, -t);
                                default -> centre.plus(-t, d);
                            };
                    if (clear(l, p, top)) return p;
                }
            }
        }
        throw new IllegalStateException(
                "No open yard " + centre + " " + l.theme() + " " + l.seed());
    }

    private static boolean clear(RaidLayout l, Spot p, int top) {
        if (Math.abs(p.x()) >= l.radiusX() - 3 || Math.abs(p.z()) >= l.radiusZ() - 3) return false;
        for (int dx = -1; dx <= 1; dx++)
            for (int dz = -1; dz <= 1; dz++) {
                int x = p.x() + dx, z = p.z() + dz;
                if (l.material(x, 0, z) == null
                        || l.material(x, 1, z) != null
                        || l.material(x, 2, z) != null) return false;
            }
        for (int h = 3; h <= top; h++) if (l.material(p.x(), h, p.z()) != null) return false;
        for (var site : l.sites().values()) {
            int r = site.kind() == Kind.EXIT ? 8 : site.kind() == Kind.POWER ? 4 : 2;
            if (near(p, site.at(), r)) return false;
        }
        for (var other : l.pads()) if (near(p, other, 3)) return false;
        for (var entry : l.entries(true)) if (near(p, entry, 6)) return false;
        for (var guard : l.posts()) if (near(p, guard, 1)) return false;
        for (var camp : l.outposts()) if (near(p, camp.at(), 1)) return false;
        return !near(p, l.boss(), 2);
    }

    private static boolean near(Spot a, Spot b, int radius) {
        return Math.abs(a.x() - b.x()) <= radius && Math.abs(a.z() - b.z()) <= radius;
    }
}
