package cn.contribution.raid;

import cn.contribution.raid.RaidMission.Pack;
import cn.contribution.raid.world.RaidLayout;
import cn.contribution.raid.world.RaidLayout.Kind;
import cn.contribution.raid.world.RaidLayout.Site;
import cn.contribution.raid.world.RaidLayout.Spot;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Random;

/**
 * Paired trials on one seed. Every player survives. This isolates shared supplies from uncertain
 * survival, navigation time, kills, spending and first-extraction bonuses.
 */
public final class RaidSquadSamples {
    private final RaidLayout map;
    private final RaidRoute.Targets targets;
    private final Site gate;
    private final List<Site> powers, vault, equipment, core;

    private RaidSquadSamples(RaidLayout map) {
        this.map = map;
        targets = new RaidRoute.Targets(map);
        gate = targets.exits().stream().filter(s -> s.value() == 0).findFirst().orElseThrow();
        var sites = new ArrayList<>(map.sites().values());
        Collections.shuffle(sites, new Random(map.seed() + 17012L));
        powers = sites.stream().filter(s -> s.kind() == Kind.POWER).toList();
        core = sites.stream().filter(s -> s.kind() == Kind.CORE).toList();
        vault = sites.stream().filter(s -> s.kind() == Kind.CACHE && s.value() == 2).toList();
        equipment =
                sites.stream()
                        .filter(
                                s ->
                                        (s.kind() == Kind.CACHE || s.kind() == Kind.LOFT)
                                                && s.value() == 1)
                        .toList();
    }

    private static void touch(RaidMission mission, Pack pack, Site site) {
        if (!RaidTestLoot.pick(mission, pack, site).changed()) throw new AssertionError(site);
    }

    private int cash(RaidMission mission, Pack pack) {
        for (int t = 0; t < RaidMission.EVAC_TICKS; t++) mission.evacuate(pack, gate, true);
        var receipt = pack.extract();
        return receipt.value() + receipt.reward();
    }

    /** Give each member two equipment caches, then distribute up to two vault caches in rounds. */
    private int coreRun(int members) {
        var mission = new RaidMission(map);
        var packs = new ArrayList<Pack>();
        for (int i = 0; i < members; i++) packs.add(new Pack(RaidAccount.Kit.FREE));
        int turn = 0;
        for (var site : powers) touch(mission, packs.get(turn++ % members), site);
        RaidGoalChecks.unlock(map, mission, packs.get(turn % members));
        int needed = 2 * members - packs.stream().mapToInt(Pack::size).sum();
        touch(mission, packs.get(turn++ % members), core.getFirst());
        for (var s : equipment) {
            if (needed == 0) break;
            if (!mission.opened(s.at())) {
                touch(mission, packs.get(turn++ % members), s);
                needed--;
            }
        }
        for (int i = 0; i < Math.min(2 * members, vault.size()); i++)
            touch(mission, packs.get(turn++ % members), vault.get(i));
        int proceeds = 0, count = 0, controls = 0, relics = 0;
        for (var pack : packs) {
            count += pack.size();
            controls += pack.stations();
            if (pack.core()) relics++;
            proceeds += cash(mission, pack);
        }
        if (count != 2 * members + Math.min(2 * members, 4) + 1 || controls != 2 || relics != 1)
            throw new AssertionError("Core supply conservation");
        return proceeds;
    }

    /**
     * Walkers choose at the same time. A claimed target prompts a new compass query at the cache.
     */
    private String patrol(int members) {
        var mission = new RaidMission(map);
        var initial = new ArrayList<Site>();
        var guidance = new RaidRoute.Guidance(members > 1);
        var packs = new ArrayList<Pack>();
        for (int i = 0; i < members; i++) {
            Spot entry = map.entries(false).get(i);
            var pack = new Pack(RaidAccount.Kit.FREE);
            packs.add(pack);
            initial.add(
                    guidance.next(
                            RaidRoute.PATROL, targets, mission, pack, 0, entry.x(), entry.z()));
        }
        var order = new ArrayList<Integer>();
        for (int i = 0; i < members; i++) order.add(i);
        Collections.shuffle(order, new Random(map.seed() + 971));
        int served = 0, proceeds = 0, redirected = 0;
        double distance = 0;
        for (int index : order) {
            var entry = map.entries(false).get(index);
            var pack = packs.get(index);
            Site site = initial.get(index);
            if (guidance.next(RaidRoute.PATROL, targets, mission, pack, 30, entry.x(), entry.z())
                    != site) throw new AssertionError("compass drift");
            distance += site.at().distance(entry.x(), entry.z());
            if (mission.opened(site.at())) {
                redirected++;
                var previous = site.at();
                site =
                        guidance.next(
                                RaidRoute.PATROL,
                                targets,
                                mission,
                                pack,
                                0,
                                previous.x(),
                                previous.z());
                if (site.kind() != Kind.EXIT)
                    distance += site.at().distance(previous.x(), previous.z());
            }
            if (site.kind() != Kind.EXIT) {
                touch(mission, pack, site);
                served++;
            }
            guidance.release(pack);
            proceeds += cash(mission, pack);
        }
        return new HashSet<>(initial).size()
                + ","
                + served
                + ","
                + redirected
                + ","
                + Math.round(distance * 10)
                + ","
                + proceeds;
    }

    public static void main(String[] args) throws IOException {
        Path out = Path.of(args[0]);
        Files.createDirectories(out.getParent());
        var rng = new Random(902325);
        try (var writer = Files.newBufferedWriter(out)) {
            writer.write(
                    "theme,sample,size,targets,served,redirects,travel_dm,patrol,solo_core,group_core\n");
            for (var theme : RaidLayout.Theme.values())
                for (int i = 0; i < 96; i++) {
                    var trial = new RaidSquadSamples(RaidLayout.create(theme, rng.nextLong()));
                    int solo = trial.coreRun(1);
                    for (int size = 1; size <= 6; size++) {
                        writer.write(
                                theme
                                        + ","
                                        + i
                                        + ","
                                        + size
                                        + ","
                                        + trial.patrol(size)
                                        + ","
                                        + solo
                                        + ","
                                        + trial.coreRun(size)
                                        + "\n");
                    }
                }
        }
        System.out.println("Raid squads: 768 maps x 6 team sizes, paired patrol and core complete");
    }
}
