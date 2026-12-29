package cn.contribution.raid;

import cn.contribution.raid.world.RaidLayout;
import cn.contribution.raid.world.RaidLayout.Spot;
import cn.contribution.raid.world.RaidLayout.Theme;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Locale;
import java.util.function.Predicate;

/**
 * One local, level-floor replay per visible starting tile. No clipping corners, no paid kit, jumps,
 * sprints, interrupts, resistances or free hits. This is a geometry probe, not a win rate.
 */
public final class RaidCounterplaySamples {
    private static final int N = 32, REACTION = 10, STEP = 5, R = 9;
    private static final Spot CENTER = new Spot(0, 0);
    private static final int[][] DIR = {{0, -1}, {-1, 0}, {1, 0}, {0, 1}};
    private final RaidLayout map;
    private final RaidThreat boss;
    private final boolean[][] walk = new boolean[R * 2 + 1][R * 2 + 1],
            sight = new boolean[R * 2 + 1][R * 2 + 1];
    private final StringBuilder grid = new StringBuilder();

    private RaidCounterplaySamples(RaidLayout map) {
        this.map = map;
        boss = RaidCast.roster(map.theme()).getFirst();
        for (int z = -R; z <= R; z++) {
            for (int x = -R; x <= R; x++) {
                Spot at = map.boss().plus(x, z);
                boolean site = map.sites().containsKey(at);
                var surface = map.material(at.x(), 0, at.z());
                boolean wall = map.material(at.x(), 2, at.z()) != null;
                boolean floor = surface != null && !surface.equals("magma_block");
                boolean open = floor && !site && !wall && map.material(at.x(), 1, at.z()) == null;
                walk[x + R][z + R] = open && (x != 0 || z != 0);
                sight[x + R][z + R] = visible(x, z);
                grid.append(
                        x == 0 && z == 0
                                ? 'B'
                                : site ? 'o' : wall ? '#' : !open ? 'x' : material(surface));
            }
            grid.append('\n');
        }
    }

    private static char material(String name) {
        return switch (name) {
            case "blue_ice", "packed_ice", "ice" -> 'i';
            case "waxed_cut_copper",
                    "yellow_terracotta",
                    "black_concrete",
                    "smooth_red_sandstone" ->
                    't';
            case "polished_diorite", "pearlescent_froglight" -> 'p';
            case "dark_prismarine" -> 'w';
            case "rooted_dirt", "moss_block" -> 'g';
            default -> '.';
        };
    }

    private boolean visible(int dx, int dz) {
        // Straight eye ray between two tile centers at constant height.
        int n = Math.max(Math.abs(dx), Math.abs(dz)) * 12;
        for (int i = 1; i < n; i++) {
            Spot p =
                    map.boss()
                            .plus(
                                    (int) Math.floor(.5 + dx * i / (double) n),
                                    (int) Math.floor(.5 + dz * i / (double) n));
            if (map.material(p.x(), 2, p.z()) != null) return false;
        }
        return true;
    }

    private boolean walkable(Spot p) {
        return Math.abs(p.x()) <= R && Math.abs(p.z()) <= R && walk[p.x() + R][p.z() + R];
    }

    private boolean seen(Spot p) {
        return sight[p.x() + R][p.z() + R];
    }

    private record Route(Spot start, Spot end, String path) {
        int steps() {
            return path.length();
        }
    }

    private Route route(Spot from, Predicate<Spot> accept) {
        if (!walkable(from)) throw new AssertionError(map.theme() + " bad start " + from);
        var paths = new HashMap<Spot, String>();
        paths.put(from, "");
        var queue = new ArrayDeque<Spot>();
        queue.add(from);
        while (!queue.isEmpty()) {
            var current = queue.remove();
            String path = paths.get(current);
            if (accept.test(current)) return new Route(from, current, path);
            for (int i = 0; i < DIR.length; i++) {
                var next = current.plus(DIR[i][0], DIR[i][1]);
                if (walkable(next) && !paths.containsKey(next)) {
                    paths.put(next, path + "NWES".charAt(i));
                    queue.add(next);
                }
            }
        }
        return null;
    }

    private RaidStrike.Aim aim(Spot p) {
        var strike = RaidTactics.next(boss, 0, 0, false);
        int distance = p.x() * p.x() + p.z() * p.z();
        return RaidTactics.atRange(strike, distance).aim(0, 0, 0, p.x(), p.z());
    }

    private boolean safe(RaidStrike.Aim aim, Spot p) {
        return !aim.hits(p.x(), 0, p.z()) || !seen(p);
    }

    private record Probe(Route route, int required, RaidStrike.Aim first) {}

    private void draw(Probe probe, StringBuilder plans) {
        var p = probe.route;
        var start = p.start;
        var old =
                boss == RaidThreat.ARCHIVIST || boss == RaidThreat.REGENT
                        ? boss.finisher.aim(0, 0, 0, start.x(), start.z())
                        : null;
        plans.append(
                        map.theme()
                                + " "
                                + start.x()
                                + " "
                                + start.z()
                                + " "
                                + p.path()
                                + " "
                                + boss.windup()
                                + "\n")
                .append(grid);
        for (int z = -R; z <= R; z++) {
            for (int x = -R; x <= R; x++) {
                var target = new Spot(x, z);
                int mask =
                        (safe(probe.first, target) ? 0 : 1)
                                | (old == null || safe(old, target) ? 0 : 2);
                plans.append(mask);
            }
            plans.append('\n');
        }
    }

    private Probe special() {
        var t = map.theme();
        var start =
                switch (t) {
                    case DEPOT -> new Spot(4, 0);
                    case FROST -> new Spot(0, -4);
                    case BLOOM -> new Spot(-1, -3);
                    default -> new Spot(0, -3);
                };
        if (!seen(start)) throw new AssertionError("Blocked setup " + t);
        var attack = aim(start);
        if (t == Theme.DEPOT) {
            // Four tiles plus 0.1 toward the buffer. Both buffers must actually exist.
            if (RaidTactics.atRange(boss.opener, 4.1 * 4.1) != RaidStrike.TRACK)
                throw new AssertionError(t);
            for (int sign : new int[] {-1, 1}) {
                var b = map.boss().plus(5 * sign, 0);
                if (!"black_concrete".equals(map.material(b.x(), 2, b.z())))
                    throw new AssertionError(t);
            }
            attack = RaidStrike.TRACK.aim(0, 0, 0, 4.1, 0);
        }
        var locked = attack;
        Route path =
                route(
                        start,
                        p -> {
                            int sq = p.x() * p.x() + p.z() * p.z();
                            return switch (t) {
                                case BLOOM -> !seen(p);
                                case REEF -> sq < 4 && safe(locked, p);
                                case FORGE -> p.z() > 0 && safe(locked, p) && seen(p);
                                case DUNE -> sq < 4 && safe(locked, p) && seen(p);
                                case FROST ->
                                        p.x() == 0 && p.z() <= -6 && safe(locked, p) && seen(p);
                                case GROVE -> safe(locked, p) && seen(p);
                                case DEPOT -> Math.abs(p.z()) >= 2 && safe(locked, p);
                                case ARCHIVE -> {
                                    var old = boss.finisher.aim(0, 0, 0, start.x(), start.z());
                                    yield safe(locked, p)
                                            && safe(old, p)
                                            && seen(p)
                                            && RaidTactics.rebound(old, 0, 0, 0, 0);
                                }
                            };
                        });
        if (path == null) throw new AssertionError("No counterplay " + t);
        if (t == Theme.GROVE && path.steps() * STEP + 15 + 5 > boss.recovery(locked.spell(), false))
            throw new AssertionError("Late sprout");
        int ticks = REACTION + path.steps() * STEP + (t == Theme.BLOOM ? 10 : 0);
        if (ticks > boss.windup()) throw new AssertionError(t + " late " + path + " " + ticks);
        if (t == Theme.FORGE
                && map.sites().values().stream()
                                .filter(s -> s.kind() == RaidLayout.Kind.CONTROL)
                                .count()
                        != 2) throw new AssertionError("Missing pumps");
        return new Probe(path, ticks, locked);
    }

    private void sample(int[] totals) {
        for (int x = -5; x <= 5; x++)
            for (int z = -5; z <= 5; z++) {
                var start = new Spot(x, z);
                int sq = x * x + z * z;
                if (sq > 25 || sq < 4 || !walkable(start) || !seen(start)) continue;
                var spell = aim(start);
                if (safe(spell, start)) continue;
                totals[0]++;
                var path = route(start, p -> safe(spell, p));
                if (path == null) throw new AssertionError(map.theme() + " sealed pocket " + start);
                if (REACTION + STEP * path.steps() <= boss.windup()) totals[1]++;
                totals[2] = Math.max(totals[2], path.steps());
                if (20 + STEP * path.steps() <= boss.windup()) totals[3]++;
            }
    }

    public static void main(String[] args) throws Exception {
        var dest = Path.of(args[0]);
        Files.createDirectories(dest);
        var summary =
                new StringBuilder(
                        "theme,maps,threatened,escape_after_10t,max_steps,escape_after_20t,setup_steps,required_ticks,windup_ticks\n");
        var plans = new StringBuilder();
        for (var t : Theme.values()) {
            var totals = new int[4];
            int longest = 0, required = 0;
            for (int i = 0; i < N; i++) {
                var arena = new RaidCounterplaySamples(RaidLayout.create(t, i));
                var probe = arena.special();
                arena.sample(totals);
                longest = Math.max(longest, probe.route.steps());
                required = Math.max(required, probe.required);
                if (i == 0) arena.draw(probe, plans);
            }
            if (totals[0] == 0 || totals[1] != totals[0] || totals[3] != totals[0])
                throw new AssertionError(t + " " + totals[1] + " " + totals[3] + "/" + totals[0]);
            var line =
                    String.format(
                            Locale.ROOT,
                            "%s,%d,%d,%d,%d,%d,%d,%d,%d%n",
                            t,
                            N,
                            totals[0],
                            totals[1],
                            totals[2],
                            totals[3],
                            longest,
                            required,
                            RaidCast.roster(t).getFirst().windup());
            System.out.print(line);
            summary.append(line);
        }
        Files.writeString(dest.resolve("counterplay.csv"), summary.toString().replace("\r", ""));
        Files.writeString(dest.resolve("arenas.txt"), plans);
    }
}
