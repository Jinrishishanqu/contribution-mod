package cn.contribution.raid;

import cn.contribution.raid.world.RaidLayout;
import cn.contribution.raid.world.RaidLayout.Site;
import cn.contribution.raid.world.RaidLayout.Spot;
import cn.contribution.raid.world.RaidLayout.Theme;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/** Paired outer-layout measurements. Keep the 1.1.0 sampling protocol for comparisons. */
public final class RaidFieldSurvey {
    private static int dx(Spot a, Spot b) {
        return Math.abs(a.x() - b.x());
    }

    private static int dz(Spot a, Spot b) {
        return Math.abs(a.z() - b.z());
    }

    private static int steps(Spot a, Spot b) {
        return dx(a, b) + dz(a, b);
    }

    private static String relative(Spot origin, Site target) {
        return dx(origin, target.at()) + "/" + target.height() + "/" + dz(origin, target.at());
    }

    private static String local(Spot origin, Site target) {
        int x = dx(origin, target.at()), z = dz(origin, target.at());
        return Math.min(x, z) + "/" + target.height() + "/" + Math.max(x, z);
    }

    private static boolean clear(RaidLayout map, Spot p) {
        return map.material(p.x(), 1, p.z()) == null && map.material(p.x(), 2, p.z()) == null;
    }

    private static int sight(RaidLayout map, Spot p) {
        int open = 0;
        for (var v : new int[][] {{0, 1}, {0, -1}, {1, 0}, {-1, 0}}) {
            int i = 1;
            while (i <= 10 && clear(map, p.plus(v[0] * i, v[1] * i))) i++;
            if (i == 11) open++;
        }
        return open;
    }

    private static Site nearest(RaidLayout map, Spot at, RaidLayout.CacheRole role) {
        Site best = null;
        for (var s : map.sites().values())
            if (s.role() == role && (best == null || steps(at, s.at()) < steps(at, best.at())))
                best = s;
        if (best == null) throw new IllegalStateException();
        return best;
    }

    public static void main(String[] args) throws java.io.IOException {
        int n = 32;
        var csv = new StringBuilder();
        csv.append(
                "theme,seeds,drops,outposts,patrolOffsets,transportOffsets,surveyOffsets,surveyShapes,highSurvey,highSupplies,patrolSteps,exitSteps,exitExtraSteps,extra10pct,townClearRays,windup,cooldown,stagger\n");
        for (var t : Theme.values()) {
            Set<String> p = new HashSet<>(),
                    q = new HashSet<>(),
                    u = new HashSet<>(),
                    v = new HashSet<>();
            int total = 0,
                    high = 0,
                    supply = 0,
                    plots = 0,
                    first = 0,
                    exit = 0,
                    over = 0,
                    rays = 0,
                    extra = 0;
            for (int seed = 0; seed < n; seed++) {
                var m = RaidLayout.create(t, seed);
                for (var a : t.field().drops()) {
                    var patrol = nearest(m, a, RaidLayout.CacheRole.PATROL);
                    var transport = nearest(m, a, RaidLayout.CacheRole.FIELD_KIT);
                    p.add(relative(a, patrol));
                    q.add(relative(a, transport));
                    first += steps(a, patrol.at());
                    if (patrol.height() > 1) supply++;
                    if (transport.height() > 1) supply++;
                    int base = steps(a, m.exit(0).at());
                    int walk = m.egress().distance(0, a.x(), a.z());
                    if (walk < base) throw new IllegalStateException();
                    if (10 * walk >= 11 * base) over++;
                    extra += walk - base;
                    exit += walk;
                    total++;
                }
                for (var o : m.outposts()) {
                    var s = nearest(m, o.at(), RaidLayout.CacheRole.SURVEY);
                    if (Math.max(dx(o.at(), s.at()), dz(o.at(), s.at())) > 11)
                        throw new IllegalStateException();
                    u.add(relative(o.at(), s));
                    v.add(local(o.at(), s));
                    if (s.height() > 1) high++;
                    rays += sight(m, o.at());
                    plots++;
                }
            }
            var b = RaidCast.roster(t).getFirst();
            csv.append(
                    String.format(
                            Locale.ROOT,
                            "%s,%d,%d,%d,%d,%d,%d,%d,%d,%d,%.2f,%.2f,%.2f,%d,%.2f,%d,%d,%d%n",
                            t,
                            n,
                            total,
                            plots,
                            p.size(),
                            q.size(),
                            u.size(),
                            v.size(),
                            high,
                            supply,
                            (double) first / total,
                            (double) exit / total,
                            (double) extra / total,
                            over,
                            (double) rays / plots,
                            b.windup(),
                            b.cooldown(),
                            b.stagger(1)));
        }
        if (args.length == 0) System.out.print(csv);
        else {
            var out = java.nio.file.Path.of(args[0]);
            java.nio.file.Files.createDirectories(out.getParent());
            java.nio.file.Files.writeString(out, csv);
            System.out.println("Raid district survey: " + out);
        }
    }
}
