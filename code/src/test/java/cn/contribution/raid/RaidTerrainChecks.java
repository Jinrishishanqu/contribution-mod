package cn.contribution.raid;

import cn.contribution.raid.world.RaidLayout;
import cn.contribution.raid.world.RaidLayout.Kind;
import cn.contribution.raid.world.RaidLayout.Site;
import cn.contribution.raid.world.RaidLayout.Spot;
import cn.contribution.raid.world.RaidLayout.Theme;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Locale;

/** Paired-seed, ground-level comparison. Counts only unconditional full-height walking space. */
public final class RaidTerrainChecks {
    private static final int GRID = 513;
    private final RaidLayout map;
    private final int[] dirs;
    final BitSet blocked;
    final BitSet interior = new BitSet(GRID * GRID);
    final int[] dist, prev, queue;

    private RaidTerrainChecks(RaidLayout map) {
        this.map = map;
        dirs = new int[] {-map.width(), 1, map.width(), -1};
        dist = new int[map.plane()];
        prev = new int[dist.length];
        queue = new int[dist.length];
        blocked = new BitSet(dist.length);
        for (int i = 0; i < map.plane(); i++) {
            if (map.material(i + map.plane()) == null && map.material(i + 2 * map.plane()) == null)
                continue;
            blocked.set(i);
            int x = i % map.width() - map.radiusX(), z = i / map.width() - map.radiusZ();
            if (Math.abs(x) <= 128 && Math.abs(z) <= 128) interior.set(cell(x, z));
        }
    }

    private static int cell(int x, int z) {
        return (256 + z) * GRID + 256 + x;
    }

    private boolean passes(BitSet route) {
        for (int i = route.nextSetBit(0); i >= 0; i = route.nextSetBit(i + 1)) {
            int x = i % GRID - 256, z = i / GRID - 256;
            if (Math.abs(x) >= map.radiusX()
                    || Math.abs(z) >= map.radiusZ()
                    || blocked.get(map.offset(x, 0, z))) return false;
        }
        return true;
    }

    private void flood(int origin) {
        if (blocked.get(origin)) throw new AssertionError("Obstructed start " + origin);
        Arrays.fill(dist, -1);
        dist[origin] = 0;
        prev[origin] = -1;
        int end = 1;
        queue[0] = origin;
        for (int i = 0; i < end; i++) {
            int pos = queue[i];
            for (int offset : dirs) {
                int next = pos + offset;
                if (!blocked.get(next) && dist[next] == -1) {
                    dist[next] = dist[pos] + 1;
                    prev[next] = pos;
                    queue[end++] = next;
                }
            }
        }
    }

    private int at(Spot p) {
        return map.offset(p.x(), 0, p.z());
    }

    private int approach(Site site) {
        int target = at(site.at()), best = -1;
        if (site.kind() == Kind.EXIT) return target;
        for (int d : dirs) {
            int p = target + d;
            if (dist[p] >= 0 && (best == -1 || dist[p] < dist[best])) best = p;
        }
        if (best < 0) throw new AssertionError(map.theme() + " " + site + " " + map.seed());
        return best;
    }

    private static int union(BitSet a, BitSet b, boolean both) {
        var c = (BitSet) a.clone();
        if (both) c.and(b);
        else c.or(b);
        return c.cardinality();
    }

    private static double similarity(BitSet a, BitSet b) {
        return (double) union(a, b, true) / union(a, b, false);
    }

    private Site site(Kind kind, int id) {
        return map.sites().values().stream()
                .filter(s -> s.kind() == kind && s.value() == id)
                .findFirst()
                .orElseThrow();
    }

    private int openLines() {
        int visible = 0;
        for (int x = -108; x <= 108; x += 4)
            for (int z = -108; z <= 108; z += 4) {
                int cell = map.offset(x, 0, z);
                if (blocked.get(cell)) continue;
                for (int dir : dirs) {
                    int i = 1;
                    while (i <= 24 && !blocked.get(cell + i * dir)) i++;
                    if (i > 24) visible++;
                }
            }
        return visible;
    }

    private BitSet trip(Spot start) {
        flood(at(start));
        BitSet path = new BitSet(GRID * GRID);
        for (int p = approach(site(Kind.CORE, 2)); p >= 0; p = prev[p])
            path.set(cell(p % map.width() - map.radiusX(), p / map.width() - map.radiusZ()));
        return path;
    }

    private void validateWalks() {
        for (var point : map.outposts()) reach(point.at(), "outpost");
        for (int players = 1; players <= 6; players++) {
            var homes = map.patrols(players);
            if (homes.size() < 5 || homes.size() > 3 + 2 * players)
                throw new AssertionError("Patrol size");
            if (!homes.equals(map.patrols(players))
                    || homes.stream().distinct().count() != homes.size())
                throw new AssertionError("Patrol seed or duplicates");
            for (var home : homes) {
                reach(home, "patrol");
                for (var pad : map.folds().keySet()) {
                    if (home.distance(pad.x(), pad.z()) < 8)
                        throw new AssertionError("Patrol blocks fold " + home);
                }
            }
            for (var drop : map.entries(true)) {
                for (var home : homes)
                    if (home.distance(drop.x(), drop.z()) < 28)
                        throw new AssertionError(
                                "Unsafe landing " + map.theme() + " " + drop + " " + home);
            }
        }
        for (var point : map.posts()) reach(point, "guard");
        for (var p : map.entries(true)) reach(p, "contested");
        for (var p : map.entries(false)) reach(p, "co-op");
        reach(map.boss(), "boss");
        for (var s : map.sites().values()) {
            if (s.kind() == Kind.EXIT) reach(s.at(), "exit");
            else if (s.height() <= 1) approach(s);
        }
    }

    private void reach(Spot p, String name) {
        if (dist[at(p)] < 0)
            throw new AssertionError(
                    map.theme()
                            + " "
                            + map.seed()
                            + " unreachable "
                            + name
                            + " "
                            + p
                            + " "
                            + map.material(p.x(), 1, p.z())
                            + " "
                            + map.material(p.x(), 2, p.z()));
    }

    public static void main(String[] args) throws IOException {
        int count = args.length == 0 ? 64 : Integer.parseInt(args[0]);
        var themes = Theme.values();
        int n = themes.length;
        StringBuilder rows = new StringBuilder("seed\ttheme\tstart\texit\tcore\tlines\toccupied\n");
        var matrix = new double[n][n];
        int[][] routes = new int[n][n];
        int[] worst = new int[n], near = new int[n];
        Arrays.fill(near, 10000);
        int[] lines = new int[n], exits = new int[n], cores = new int[n];
        long[] times = new long[n * count];
        for (int sample = 0; sample < count; sample++) {
            long seed = sample * 5923031L;
            var runs = new RaidTerrainChecks[n];
            var paths = new BitSet[n];
            for (int i = 0; i < n; i++) {
                long before = System.nanoTime();
                var map = RaidLayout.create(themes[i], seed);
                times[sample * n + i] = System.nanoTime() - before;
                var m = runs[i] = new RaidTerrainChecks(map);
                RaidStructureChecks.verify(map);
                var start = map.entries(false).getFirst();
                paths[i] = m.trip(start);
                m.validateWalks();
                int walk = m.dist[m.approach(m.site(Kind.EXIT, 0))],
                        core = paths[i].cardinality() - 1;
                m.flood(m.at(map.exit(0).at()));
                for (boolean mode : new boolean[] {true, false})
                    for (Spot startAt : map.entries(mode)) {
                        int d = m.dist[m.at(startAt)];
                        if (d != map.egress().distance(0, startAt.x(), startAt.z()))
                            throw new AssertionError("Return steps");
                        if (d > 540)
                            throw new AssertionError(
                                    "Long return " + map.theme() + " " + d + " " + map.seed());
                        worst[i] = Math.max(worst[i], d);
                        near[i] = Math.min(near[i], d);
                    }
                if (walk < 0) throw new AssertionError("Free exit " + themes[i] + " " + seed);
                int rays = m.openLines();
                exits[i] += walk;
                cores[i] += core;
                lines[i] += rays;
                rows.append(
                        seed
                                + "\t"
                                + themes[i]
                                + "\t"
                                + start.x()
                                + ","
                                + start.z()
                                + "\t"
                                + walk
                                + "\t"
                                + core
                                + "\t"
                                + rays
                                + "\t"
                                + m.interior.cardinality()
                                + "\n");
            }
            for (int i = 0; i < n; i++)
                for (int k = 0; k < n; k++) {
                    matrix[i][k] += similarity(runs[i].interior, runs[k].interior);
                    if (runs[k].passes(paths[i])) routes[i][k]++;
                }
        }
        if (count == 64) RaidStructureChecks.report();
        System.out.println(
                "Interior blocker Jaccard %, clear 24-cell rays, free exit d, core d, walks clear"
                        + " on others:");
        for (int i = 0; i < n; i++) {
            System.out.printf(Locale.ROOT, "%-8s", themes[i]);
            for (int k = 0; k < n; k++)
                System.out.printf(Locale.ROOT, "%5.1f", matrix[i][k] * 100 / count);
            System.out.printf(
                    Locale.ROOT,
                    " | %4d %4d %4d | %s%n",
                    lines[i] / count,
                    exits[i] / count,
                    cores[i] / count,
                    Arrays.toString(routes[i]));
        }
        System.out.println(
                "Nearest " + Arrays.toString(near) + " farthest " + Arrays.toString(worst));
        Arrays.sort(times);
        System.out.printf(
                Locale.ROOT,
                "Layout build µs (uncontrolled JVM, no block writes) median %d p95 %d max %d%n",
                times[times.length / 2] / 1000,
                times[times.length * 95 / 100] / 1000,
                times[times.length - 1] / 1000);
        if (args.length >= 2) Files.writeString(Path.of(args[1]), rows);
    }
}
