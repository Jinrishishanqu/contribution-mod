package cn.contribution.raid;

import cn.contribution.raid.world.RaidLayout;
import cn.contribution.raid.world.RaidLayout.Kind;
import cn.contribution.raid.world.RaidLayout.Theme;

import java.util.HashSet;
import java.util.Set;

/** Derive room sockets from final blocks rather than trusting the planning graph. */
final class RaidStructureChecks {
    private static final int[] X = {0, 1, 0, -1}, Z = {-1, 0, 1, 0};
    private static final Set<Long> signatures = new HashSet<>();
    private static int cuts, approaches, branches;
    private static int minEdges = 40, maxEdges = 0;

    static void verify(RaidLayout l) {
        for (var site : l.sites().values()) {
            var p = site.at();
            if (site.kind() == Kind.POWER) {
                var guard = l.posts().get(site.value() - 1);
                if (guard.distance(p.x(), p.z()) > 4 || p.x() * guard.x() <= 0)
                    fail(l, "Sentry " + guard + " of " + p);
            }
            if (site.kind() == Kind.CACHE || site.kind() == Kind.LOFT) {
                int h = site.kind() == Kind.LOFT ? 6 : 1;
                if (!"barrel".equals(l.material(p.x(), h, p.z())))
                    fail(l, "Cache overwritten " + p);
                if (l.theme() == Theme.ARCHIVE && l.material(p.x(), h + 1, p.z()) != null)
                    fail(l, "Missing lamp space " + p);
            }
            if (site.kind() == Kind.SEAM
                    && !"deepslate_copper_ore".equals(l.material(p.x(), 1, p.z())))
                fail(l, "Buried vein " + p);
            if (site.kind() == Kind.SHUTTER)
                for (int y = 1; y <= 2; y++)
                    if (!"mangrove_planks".equals(l.material(p.x(), y, p.z())))
                        fail(l, "Bad panel " + p);
        }
        if (l.sites().values().stream().filter(s -> s.kind() == Kind.SEAM).count() != 12)
            fail(l, "Missing veins");
        for (var pad : l.pads()) {
            if (!"waxed_chiseled_copper".equals(l.material(pad.x(), 0, pad.z())))
                fail(l, "Socket material");
            for (int h = 1; h <= 10; h++)
                if (l.material(pad.x(), h, pad.z()) != null) fail(l, "Launch obstruction");
            // Even with all columns present, any path through a socket can be rerouted
            // along its eight neighbours. No socket can touch another's detour or an exit.
            for (int x = -1; x <= 1; x++)
                for (int z = -1; z <= 1; z++) {
                    var a = pad.plus(x, z);
                    if (l.material(a.x(), 0, a.z()) == null
                            || l.material(a.x(), 1, a.z()) != null
                            || l.material(a.x(), 2, a.z()) != null
                            || (!a.equals(pad) && l.pads().contains(a)))
                        fail(l, "No walk around socket " + pad);
                }
            for (int exit = 0; exit <= 2; exit++)
                if (l.exit(exit).at().distance(pad.x(), pad.z()) <= 8) fail(l, "Socket at exit");
        }
        if (l.theme() == Theme.ARCHIVE) archive(l);
        if (switch (l.theme()) {
            case GROVE, DUNE, REEF, BLOOM -> true;
            default -> false;
        }) {
            for (var room : l.zones()) {
                var c = room.at();
                int x = c.x(), z = c.z();
                if (Math.abs(z - l.theme().field().landmark().z()) < 18
                        || Math.abs(z - l.theme().field().landmark().z()) > 39
                        || room.name().contains("配电")
                        || room.name().contains(l.theme().control())) continue;
                int radius = l.theme() == Theme.GROVE || l.theme() == Theme.REEF ? 5 : 6;
                int entrances = 0;
                for (int dir = 0; dir < 4; dir++) {
                    boolean clear = true;
                    for (int i = 0; i <= radius; i++) {
                        if (!open(l, x + i * X[dir], z + i * Z[dir])) {
                            clear = false;
                            break;
                        }
                    }
                    if (clear) entrances++;
                }
                if (entrances < 2) fail(l, "Single entry " + room);
                approaches++;
            }
        }
    }

    private static boolean open(RaidLayout l, int x, int z) {
        return l.material(x, 1, z) == null && l.material(x, 2, z) == null;
    }

    private static void archive(RaidLayout l) {
        int[] neighbors = new int[25];
        long mask = 0;
        int index = 0;
        for (int i = 0; i < 25; i++) {
            int x = i % 5 - 2, z = i / 5 - 2;
            for (int dir = 1; dir <= 2; dir++) {
                int a = X[dir], b = Z[dir];
                if (x + a > 2 || z + b > 2) continue;
                int u = 16 * x + 8 * a, v = 16 * z + 8 * b;
                boolean door = open(l, u, v);
                for (int side = -1; side <= 1; side++) {
                    if (open(l, u + side * b, v + side * a) != door)
                        fail(l, "Partial doorway " + u + "," + v);
                    if (door && l.material(u + side * b, 3, v + side * a) != null)
                        fail(l, "Low headroom");
                }
                if (door) {
                    int paired = i + a + 5 * b;
                    neighbors[i] |= 1 << paired;
                    neighbors[paired] |= 1 << i;
                    mask |= 1L << index;
                }
                index++;
            }
        }
        int e = Long.bitCount(mask);
        if (e < 28 || e > 32 || Integer.bitCount(neighbors[12]) != 4) fail(l, "Door count " + e);
        signatures.add(mask);
        minEdges = Math.min(minEdges, e);
        maxEdges = Math.max(maxEdges, e);
        for (int blocked = 0; blocked < 25; blocked++) {
            int seen = 0, frontier = blocked == 0 ? 2 : 1;
            while (frontier != 0) {
                int next = Integer.lowestOneBit(frontier);
                seen |= next;
                frontier =
                        (frontier | neighbors[Integer.numberOfTrailingZeros(next)])
                                & ~(seen | 1 << blocked);
            }
            if (Integer.bitCount(seen) != 24) fail(l, "Cut at " + blocked);
            cuts++;
        }
        for (int i = 0; i < 25; i++) if (Integer.bitCount(neighbors[i]) >= 3) branches++;
    }

    private static void fail(RaidLayout l, String text) {
        throw new AssertionError(l.theme() + "/" + l.seed() + " " + text);
    }

    static void report() {
        if (signatures.size() < 60 || approaches != 64 * 4 * 6 || cuts != 64 * 25)
            throw new AssertionError("Missing coverage");
        System.out.println(
                "Raid structures: "
                        + signatures.size()
                        + " distinct socket graphs, "
                        + minEdges
                        + ".."
                        + maxEdges
                        + " edges, "
                        + cuts
                        + " room-loss checks, "
                        + branches
                        + " forks, "
                        + approaches
                        + " multi-entry sectors");
    }
}
