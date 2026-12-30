package cn.contribution.raid;

import cn.contribution.raid.world.RaidLayout;
import cn.contribution.raid.world.RaidLayout.Kind;
import cn.contribution.raid.world.RaidLayout.Site;
import cn.contribution.raid.world.RaidLayout.Spot;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

final class RaidLootChecks {
    private static final int SAMPLES = 100_000;

    private RaidLootChecks() {}

    private static void near(String key, int count, double expected) {
        double incidence = (double) count / SAMPLES;
        if (Math.abs(incidence - expected) > .006) {
            throw new AssertionError(key + " observed " + incidence + " expected " + expected);
        }
    }

    private static void verifyInventoryViews() {
        var stock = new EnumMap<Goods, Integer>(Goods.class);
        for (int pass = 0; pass < 3; pass++) {
            for (var item : Goods.values()) {
                if (pass == 2 || (pass == 1 && item.ordinal() % 3 == 0)) stock.put(item, 1);
            }
            var account =
                    new RaidAccount(
                            0,
                            0,
                            0,
                            false,
                            null,
                            0,
                            0,
                            RaidAccount.Kit.FREE,
                            stock,
                            Set.of(),
                            List.of());
            for (var page :
                    List.of(
                            RaidPages.Page.ATLAS,
                            RaidPages.Page.STORE,
                            RaidPages.Page.KIT,
                            RaidPages.Page.STOCK)) {
                var types = Goods.Type.values();
                for (int i = -1; i < types.length; i++) {
                    var category = i == -1 ? null : types[i];
                    var expected = new java.util.ArrayList<Goods>();
                    for (var item : Goods.values()) {
                        if (category != null && item.type != category) continue;
                        boolean listed =
                                switch (page) {
                                    case KIT -> stock.containsKey(item) && item.price > 0;
                                    case STOCK -> stock.containsKey(item);
                                    case STORE -> item.price > 0;
                                    case ATLAS -> true;
                                    default -> throw new AssertionError(page);
                                };
                        if (listed) expected.add(item);
                    }
                    if (!RaidInventoryPages.listed(page, account, category).equals(expected))
                        throw new AssertionError(
                                "Inventory order or visibility: " + page + "/" + category);
                }
            }
        }
    }

    static void verify() {
        verifyInventoryViews();
        for (var g : Goods.values()) {
            String source = RaidMission.source(g);
            boolean wasCommon =
                    g.ordinal() >= Goods.CABLE.ordinal() && g.ordinal() <= Goods.CLAMP.ordinal();
            boolean fromSeam = g.type == Goods.Type.TOOL || g.mineral() || wasCommon;
            if (source.contains("矿藏") != fromSeam
                    || (g.type == Goods.Type.SALVAGE && !source.contains("主控柜")))
                throw new AssertionError(g + " source: " + source);
        }
        var seeds = new Random(772314);
        for (var theme : RaidLayout.Theme.values()) {
            for (int i = 0; i < 20; i++) {
                var layout = RaidLayout.create(theme, seeds.nextLong());
                var lofts =
                        layout.sites().values().stream()
                                .filter(s -> s.kind() == Kind.LOFT)
                                .toList();
                if (lofts.size() != 2) throw new AssertionError("lofts");
                open(layout, lofts.getFirst(), lofts.getLast());
                open(layout, lofts.getLast(), lofts.getFirst());
            }
        }

        var loftA = new Spot(-14, -6);
        var loftB = new Spot(14, 6);
        var patrol = new Spot(-44, 13);
        var vault = new Spot(6, -7);
        int repeats = 0;
        var field = new EnumMap<Goods, Integer>(Goods.class);
        var parts = new EnumMap<Goods, Integer>(Goods.class);
        var archive = new EnumMap<Goods, Integer>(Goods.class);
        for (int i = 0; i < SAMPLES; i++) {
            long seed = seeds.nextLong();
            Goods first = RaidMission.loot(seed, loftA, 1);
            if (first == RaidMission.loot(seed, loftB, 1)) repeats++;
            field.merge(RaidMission.loot(seed, patrol, 0), 1, Integer::sum);
            parts.merge(first, 1, Integer::sum);
            archive.merge(RaidMission.loot(seed, vault, 2), 1, Integer::sum);
        }
        // Comparing independent draws permits legitimate repeats, including bandages.
        near("loft agreement", repeats, .06 * .06 + .94 * .94 / 14);
        if (field.size() != 11 || parts.size() != 15 || archive.size() != 14)
            throw new AssertionError("loot pools");
        checkRange(field, Goods.CABLE, Goods.CLAMP, 1.0 / 11);
        checkRange(parts, Goods.GAUGE, Goods.MOTOR, .94 / 14);
        checkRange(archive, Goods.CELL, Goods.CACHE, .73 / 10);
        near("bandages", parts.getOrDefault(Goods.BANDAGE, 0), .06);
        checkRange(archive, Goods.BADGE, Goods.RECORD, .15 / 4);
        near("blueprints", archive.getOrDefault(Goods.BLUEPRINT, 0), .12 + .15 / 4);
        System.out.printf(
                "Raid loot: matches=%d bandages=%d blueprints=%d per %d seeds%n",
                repeats, parts.get(Goods.BANDAGE), archive.get(Goods.BLUEPRINT), SAMPLES);
    }

    private static void checkRange(
            Map<Goods, Integer> pool, Goods from, Goods to, double fraction) {
        for (var g : java.util.EnumSet.range(from, to))
            near(g.name(), pool.getOrDefault(g, 0), fraction);
    }

    private static void open(RaidLayout layout, Site a, Site b) {
        var run = new RaidMission(layout);
        var me = new RaidMission.Pack(RaidAccount.Kit.FREE);
        var other = new RaidMission.Pack(RaidAccount.Kit.FREE);
        if (!RaidTestLoot.pick(run, me, a).changed()
                || RaidTestLoot.pick(run, other, a).changed()
                || !RaidTestLoot.pick(run, other, b).changed()
                || RaidTestLoot.pick(run, me, b).changed()
                || me.cargo().getFirst() != RaidMission.loot(layout.seed(), a.at(), a.value())
                || other.cargo().getFirst() != RaidMission.loot(layout.seed(), b.at(), b.value()))
            throw new AssertionError("Player or opening order changed a cache");
    }
}
