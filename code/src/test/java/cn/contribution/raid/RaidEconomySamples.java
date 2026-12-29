package cn.contribution.raid;

import cn.contribution.raid.world.RaidLayout;
import cn.contribution.raid.world.RaidLayout.Kind;
import cn.contribution.raid.world.RaidLayout.Site;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/** Reproducible successful routes for the offline wallet simulator, using shipping game rules. */
public final class RaidEconomySamples {
    private static final int MAPS = 96;

    private static void touch(RaidMission run, RaidMission.Pack pack, Site site) {
        if (!RaidTestLoot.pick(run, pack, site).changed()) throw new AssertionError(site);
    }

    private static String sample(RaidLayout map, int route, long seed) {
        var random = new Random(seed);
        var run = new RaidMission(map);
        boolean hunt = route == 3 || route == 4;
        boolean mining = route == 5;
        var kit =
                switch (route) {
                    case 4 -> new RaidAccount.Kit(List.of(Goods.SCOUT));
                    case 5 -> new RaidAccount.Kit(List.of(Goods.BORER));
                    default -> RaidAccount.Kit.FREE;
                };
        var pack = new RaidMission.Pack(kit);
        var sites = new ArrayList<>(map.sites().values());
        Collections.shuffle(sites, random);
        int[] counts =
                switch (route) {
                    case 0, 5 -> new int[] {2 + random.nextInt(3), 0, 0};
                    case 1 -> new int[] {1 + random.nextInt(3), 2 + random.nextInt(3), 0};
                    case 2 ->
                            new int[] {
                                random.nextInt(2), 2 + random.nextInt(3), 1 + random.nextInt(3)
                            };
                    // Boss, two elites, four vaults and the core. Fill other slots with
                    // equipment crates. These are controlled high-yield runs, not expected play.
                    case 3, 4 -> new int[] {0, kit.capacity() - 7, 4};
                    default -> throw new IllegalArgumentException();
                };
        int stations = mining ? 0 : Math.min(2, route);
        for (var site : sites)
            if (site.kind() == Kind.POWER && stations-- > 0) touch(run, pack, site);
        if (hunt) {
            run.defeated(run.cast.boss());
            run.defeated(run.cast.west());
            run.defeated(run.cast.east());
        }
        if (route >= 2 && !mining) {
            RaidGoalChecks.unlock(map, run, pack);
            counts[1] -= pack.size();
        }
        for (var site : sites)
            if (!run.opened(site.at())
                    && (site.kind() == Kind.CACHE || site.kind() == Kind.LOFT)
                    && counts[site.value()]-- > 0) touch(run, pack, site);
        if (route >= 2 && !mining)
            touch(
                    run,
                    pack,
                    sites.stream().filter(s -> s.kind() == Kind.CORE).findFirst().orElseThrow());
        if (hunt) {
            for (var s : sites) if (s.kind() == Kind.TROPHY) touch(run, pack, s);
            if (!pack.full() || !pack.core()) throw new AssertionError("Trophy supply");
        }
        if (mining) {
            var seam = sites.stream().filter(s -> s.kind() == Kind.SEAM).findFirst().orElseThrow();
            if (!run.dig(seam) || !pack.consume(Goods.BORER))
                throw new AssertionError("No mining charge");
            touch(run, pack, seam);
        }
        int kills =
                hunt
                        ? 3
                        : Math.max(
                                run.bossDown() ? 1 : 0,
                                random.nextInt(new int[] {2, 4, 8}[mining ? 0 : route]));
        for (int n = 0; n < kills; n++) pack.killed();
        var gate =
                sites.stream()
                        .filter(s -> s.kind() == Kind.EXIT && run.enabled(s))
                        .findFirst()
                        .orElseThrow();
        return settle(map, run, pack, gate, sites, route);
    }

    // Follow only the requested objective and take the primary, without filling
    // from extra caches on the way. Cover all six landings for the short routes.
    private static String guided(
            RaidLayout map, RaidRoute.Targets targets, RaidRoute guide, int entry) {
        var run = new RaidMission(map);
        var pack = new RaidMission.Pack(RaidAccount.Kit.FREE);
        var start = map.entries(true).get(entry);
        int route = guide == RaidRoute.PATROL ? 6 : guide == RaidRoute.SURVEY ? 7 : 8;
        for (int i = 0; i < 8; i++) {
            var next = guide.next(targets, run, pack, 0, start.x(), start.z());
            if (next.kind() == Kind.EXIT) {
                if (!run.enabled(next)
                        || (route == 6 && pack.size() != 1)
                        || (route == 7 && pack.surveyed() != 2)
                        || (route == 8 && !pack.core())) throw new AssertionError(guide);
                return settle(map, run, pack, next, map.sites().values(), route);
            }
            if (next.kind() == Kind.TROPHY) {
                if (!run.defeated(run.cast.boss())) throw new AssertionError(guide);
                pack.killed();
            } else touch(run, pack, next);
            start = next.at();
        }
        throw new AssertionError(guide);
    }

    private static String settle(
            RaidLayout map,
            RaidMission run,
            RaidMission.Pack pack,
            Site gate,
            Iterable<Site> sites,
            int route) {
        for (int n = 0; n < RaidMission.holdTicks(gate); n++) run.evacuate(pack, gate, true);
        var report = pack.extract();
        // Extra stock in the exact same physical barrels. The sampler picks the primary
        // once via the normal transfer code. A wallet policy can choose from the rest.
        var choices = new ArrayList<String>();
        int opened = 0;
        for (var site : sites) {
            if (!RaidCache.searchable(site) || !run.opened(site.at())) continue;
            var cache = run.search(site, 0);
            if (cache.pending() || cache.primary() != -1) throw new AssertionError(site);
            opened++;
            for (int i = 0; i < RaidCache.SLOTS; i++) {
                var spare = cache.stored(i);
                if (spare != null) choices.add(spare.key());
            }
        }
        if (opened != report.cargo().size() || choices.size() > opened * 3)
            throw new AssertionError("snapshot");
        return "run "
                + route
                + " "
                + report.reward()
                + " "
                + String.join(" ", report.cargo().stream().map(Goods::key).toList())
                + " | "
                + String.join(" ", choices)
                + " | "
                + map.theme().name();
    }

    public static void main(String[] args) throws IOException {
        var out = Path.of(args[0]);
        Files.createDirectories(out.getParent());
        var rows = new ArrayList<String>();
        rows.add(
                "exchange "
                        + RaidStore.EXCHANGE_COST
                        + " "
                        + RaidStore.EXCHANGE_VALUE
                        + " "
                        + RaidStore.FIRST_EXTRACT);
        for (var g : Goods.values())
            rows.add(
                    "item "
                            + g.key()
                            + " "
                            + g.type.name()
                            + " "
                            + g.price
                            + " "
                            + g.sale
                            + " "
                            + g.cooldownSeconds()
                            + " "
                            + (g.part == null ? "-" : g.part.name()));
        var rng = new Random(118093);
        for (var theme : RaidLayout.Theme.values())
            for (int i = 0; i < MAPS; i++) {
                var map = RaidLayout.create(theme, rng.nextLong());
                for (int route = 0; route < 3; route++)
                    for (int n = 0; n < 5; n++) {
                        long seed = rng.nextLong();
                        rows.add(sample(map, route, seed));
                        if (route == 0) rows.add(sample(map, 5, seed));
                    }
                var targets = new RaidRoute.Targets(map);
                for (int entry = 0; entry < 6; entry++) {
                    rows.add(guided(map, targets, RaidRoute.PATROL, entry));
                    rows.add(guided(map, targets, RaidRoute.SURVEY, entry));
                    rows.add(guided(map, targets, RaidRoute.CORE, entry));
                }
                // Pair both capacities with identical crate order, preserving older samples.
                for (int n = 0; n < 5; n++) {
                    long seed = map.seed() ^ (0xFFAB184EL * (n + 1));
                    rows.add(sample(map, 3, seed));
                    rows.add(sample(map, 4, seed));
                }
            }
        Files.write(out, rows);
        System.out.println(
                "Raid economy sample: "
                        + (rows.size() - Goods.values().length - 1)
                        + " extracted runs");
    }
}
