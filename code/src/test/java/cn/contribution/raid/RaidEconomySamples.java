package cn.contribution.raid;

import cn.contribution.raid.world.RaidLayout;
import cn.contribution.raid.world.RaidLayout.Kind;
import cn.contribution.raid.world.RaidLayout.Site;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Random;

/** Reproducible successful routes for the offline wallet simulator, using shipping game rules. */
public final class RaidEconomySamples {
    private static final int MAPS = 96;

    private static void touch(RaidMission run, RaidMission.Pack pack, Site site) {
        if (!run.interact(pack, site).changed()) throw new AssertionError(site);
    }

    private static String sample(RaidLayout map, int route, long seed) {
        var random = new Random(seed);
        var run = new RaidMission(map);
        var pack = new RaidMission.Pack(RaidAccount.Kit.FREE);
        var sites = new ArrayList<>(map.sites().values());
        Collections.shuffle(sites, random);
        int[] counts =
                switch (route) {
                    case 0 -> new int[] {2 + random.nextInt(3), 0, 0};
                    case 1 -> new int[] {1 + random.nextInt(3), 2 + random.nextInt(3), 0};
                    case 2 ->
                            new int[] {
                                random.nextInt(2), 2 + random.nextInt(3), 1 + random.nextInt(3)
                            };
                    default -> throw new IllegalArgumentException();
                };
        int stations = route;
        for (var site : sites)
            if (site.kind() == Kind.POWER && stations-- > 0) touch(run, pack, site);
        for (var site : sites)
            if ((site.kind() == Kind.CACHE || site.kind() == Kind.LOFT)
                    && counts[site.value()]-- > 0) touch(run, pack, site);
        if (route == 2)
            touch(
                    run,
                    pack,
                    sites.stream().filter(s -> s.kind() == Kind.CORE).findFirst().orElseThrow());
        int kills = random.nextInt(new int[] {2, 4, 8}[route]);
        for (int n = 0; n < kills; n++) pack.killed();
        var gate =
                sites.stream()
                        .filter(s -> s.kind() == Kind.EXIT && run.enabled(s))
                        .findFirst()
                        .orElseThrow();
        for (int n = 0; n < RaidMission.EVAC_TICKS; n++) run.evacuate(pack, gate, true);
        var report = pack.extract();
        return "run "
                + route
                + " "
                + report.reward()
                + " "
                + String.join(" ", report.cargo().stream().map(Goods::key).toList());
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
            rows.add("item " + g.key() + " " + g.type.name() + " " + g.price + " " + g.sale);
        var rng = new Random(118093);
        for (var theme : RaidLayout.Theme.values())
            for (int i = 0; i < MAPS; i++) {
                var map = RaidLayout.create(theme, rng.nextLong());
                for (int route = 0; route < 3; route++)
                    for (int n = 0; n < 5; n++) rows.add(sample(map, route, rng.nextLong()));
            }
        Files.write(out, rows);
        System.out.println(
                "Raid economy sample: "
                        + (rows.size() - Goods.values().length - 1)
                        + " extracted runs");
    }
}
