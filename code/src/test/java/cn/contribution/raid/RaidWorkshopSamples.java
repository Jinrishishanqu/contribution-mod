package cn.contribution.raid;

import cn.contribution.raid.world.RaidLayout;
import cn.contribution.raid.world.RaidLayout.CacheRole;
import cn.contribution.raid.world.RaidLayout.Kind;
import cn.contribution.raid.world.RaidLayout.Site;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/** Compare the two decisions at the very same coordinates. No demand or survival assumptions. */
public final class RaidWorkshopSamples {
    private RaidWorkshopSamples() {}

    private static int full(RaidCache cache) {
        int value = 0;
        while (cache.pending()) {
            int slot = cache.reveal(1000);
            value += cache.stored(slot).sale;
        }
        return value;
    }

    public static void main(String[] args) throws Exception {
        var text =
                new StringBuilder(
                        "theme,maps,bins,old_full,new_full,kit_value,scan_primary,near_primary,scan_full,near_full,extra_blocks,seams,mineral,pick_full,best_pick,kit_drill_net\n");
        for (var t : RaidLayout.Theme.values()) {
            int bins = 0,
                    random = 0,
                    issued = 0,
                    scan = 0,
                    near = 0,
                    scanFull = 0,
                    nearFull = 0,
                    extraBlocks = 0,
                    seams = 0,
                    mineral = 0,
                    extra = 0,
                    best = 0;
            int n = 32;
            var part = RaidPart.transport(t);
            for (int seed = 0; seed < n; seed++) {
                var map = RaidLayout.create(t, seed);
                var game = new RaidMission(map);
                var broken = new RaidMission(map);
                int top = 0;
                for (Site site : map.sites().values()) {
                    var p = site.at();
                    if (site.role() == CacheRole.FIELD_KIT) {
                        bins++;
                        var old =
                                new RaidCache(
                                        site, RaidMission.loot(seed, p, site.value()), seed, 0);
                        random += full(old);
                        issued += full(game.search(site, 0));
                        var m = new RaidMission.Pack(RaidAccount.Kit.FREE);
                        if (!RaidTestLoot.pick(game, m, site).changed()) throw new AssertionError();
                        var s = game.scan(p.x(), p.z());
                        double distance = 81;
                        Site closest = null;
                        int highest = 0;
                        for (var x : map.sites().values()) {
                            if ((x.kind() != Kind.CACHE && x.kind() != Kind.LOFT)
                                    || x.value() > 1
                                    || game.opened(x.at())) continue;
                            double d = x.at().distance(p.x(), p.z());
                            if (d > 80) continue;
                            highest = Math.max(highest, game.sample(x).sale);
                            if (d < distance) {
                                closest = x;
                                distance = d;
                            }
                        }
                        if (closest == null || s == null) throw new AssertionError();
                        var picked = s.site();
                        int verified = full(new RaidCache(picked, game.sample(picked), seed, 0));
                        int close = full(new RaidCache(closest, game.sample(closest), seed, 0));
                        if (verified != s.sale() || close > verified) throw new AssertionError();
                        scan += highest;
                        near += game.sample(closest).sale;
                        scanFull += verified;
                        nearFull += close;
                        extraBlocks +=
                                (int) Math.round(picked.at().distance(p.x(), p.z()) - distance);
                    }
                    if (site.kind() == Kind.SEAM) {
                        int value = game.assay(site).sale;
                        if (!game.dig(site) || !broken.dig(site, RaidMission.Mining.PRESSURE))
                            throw new AssertionError();
                        var intact = game.search(site, 0);
                        var rough = broken.search(site, 0);
                        if (full(rough) != value
                                || intact.stored(10).sale != value
                                || intact.stored(12) == null) throw new AssertionError();
                        seams++;
                        top = Math.max(top, value);
                        mineral += value;
                        extra += full(intact);
                    }
                }
                best += top;
            }
            if (bins != n * 6 || seams < n) throw new AssertionError(t);
            text.append(
                    String.format(
                            Locale.ROOT,
                            "%s,%d,%d,%.2f,%.2f,%d,%.2f,%.2f,%.2f,%.2f,%.2f,%d,%.2f,%.2f,%.2f,%s%n",
                            t,
                            n,
                            bins,
                            (double) random / bins,
                            (double) issued / bins,
                            part.sale,
                            (double) scan / bins,
                            (double) near / bins,
                            (double) scanFull / bins,
                            (double) nearFull / bins,
                            (double) extraBlocks / bins,
                            seams,
                            (double) mineral / seams,
                            (double) extra / seams,
                            (double) best / n,
                            part.part == RaidPart.DRILL
                                    ? String.format(
                                            Locale.ROOT,
                                            "%.2f",
                                            (double) mineral / seams - part.sale)
                                    : ""));
        }
        if (args.length == 0) System.out.print(text);
        else {
            var file = Path.of(args[0]);
            Files.createDirectories(file.getParent());
            Files.writeString(file, text);
            System.out.println("Workshop survey: " + file);
        }
    }
}
