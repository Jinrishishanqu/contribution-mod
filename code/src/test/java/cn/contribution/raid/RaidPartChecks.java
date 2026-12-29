package cn.contribution.raid;

import cn.contribution.raid.RaidMission.Pack;
import cn.contribution.raid.world.RaidLayout;
import cn.contribution.raid.world.RaidLayout.Kind;
import cn.contribution.raid.world.RaidLayout.Site;

import java.util.EnumMap;

final class RaidPartChecks {
    private RaidPartChecks() {}

    private static void require(boolean valid) {
        if (!valid) throw new AssertionError("Field workshop");
    }

    private static Pack pack() {
        return new Pack(RaidAccount.Kit.FREE);
    }

    private static void hold(RaidMission game, Pack m, Site gate, int n) {
        for (int i = 0; i < n; i++) require(!game.evacuate(m, gate, gate != null));
    }

    private static void gate(RaidMission game, Site gate, Site other) {
        var m = pack();
        require(m.prime(RaidPart.PASS) && !m.prime(RaidPart.PASS));
        hold(game, m, null, 240);
        int time = RaidMission.holdTicks(gate);
        hold(game, m, gate, time - 1);
        hold(game, m, null, 100);
        require(m.grace() == 1 && !m.stub() && m.evacuation() == 0);
        require(!m.prime(RaidPart.PASS));
        require(game.evacuate(m, gate, true));
        require(m.extract().cargo().isEmpty());

        for (int mode = 0; mode < 4; mode++) {
            var p = pack();
            require(p.prime(RaidPart.PASS));
            hold(game, p, gate, time - 1);
            hold(game, p, null, mode == 0 ? 101 : 1);
            if (mode == 1) hold(game, p, other, 5);
            if (mode == 2) p.cancel();
            if (mode == 3) {
                // The first interruption can be one tick (e.g. a transient landing).
                // Time on the pad never refills the remaining allowance.
                p = pack();
                p.prime(RaidPart.PASS);
                hold(game, p, gate, 60);
                hold(game, p, null, 15);
                hold(game, p, gate, 2);
                require(p.evacuation() == 62);
                hold(game, p, null, 85);
                require(p.grace() == 1 && p.resumed() == 1);
                hold(game, p, gate, 2);
                require(p.evacuation() == 64 && !p.stub() && p.resumed() == 2);
                hold(game, p, null, 1);
                require(p.grace() == 0);
            }
            hold(game, p, gate, time - 1);
            require(p.evacuation() == time - 1 && !p.prime(RaidPart.PASS));
            require(game.evacuate(p, gate, true));
        }
    }

    static void check() {
        var recipes = new EnumMap<RaidPart, Integer>(RaidPart.class);
        for (var g : Goods.values()) {
            require((g.type == Goods.Type.SALVAGE) == (g.part != null));
            if (g.part != null) recipes.merge(g.part, 1, Integer::sum);
        }
        require(recipes.size() == 6 && recipes.values().stream().allMatch(v -> v == 5));
        int tests = 0;
        for (var t : RaidLayout.Theme.values()) {
            var layout = RaidLayout.create(t, 5923031);
            var game = new RaidMission(layout);
            var me = pack();
            var friend = pack();
            for (var site : layout.sites().values()) {
                if (site.role() != RaidLayout.CacheRole.FIELD_KIT) continue;
                var first = game.search(site, 200);
                require(first.stored(RaidCache.PRIMARY) == RaidPart.transport(t));
                require(first.reveal(200) == RaidCache.PRIMARY && first.reveal(212) == -1);
                require(first.reveal(213) == 12);
                require(first.stored(12) != RaidPart.transport(t));
                require(RaidTestLoot.pick(game, me, site).changed());
                require(!RaidTestLoot.pick(game, friend, site).changed());
                require(me.discard(0) && !me.discard(0) && me.value() == 0);
                require(!RaidTestLoot.pick(game, friend, site).changed());
                tests++;
            }

            var p = layout.entries(true).getFirst();
            var estimate = game.scan(p.x(), p.z());
            var choice = estimate.site();
            require(choice != null && !game.opened(choice.at()));
            int best = game.sample(choice).sale;
            for (var s : layout.sites().values()) {
                if ((s.kind() == Kind.CACHE || s.kind() == Kind.LOFT)
                        && s.value() < 2
                        && !game.opened(s.at())
                        && s.at().distance(p.x(), p.z()) <= 80)
                    require(
                            RaidCache.estimate(s, game.sample(s), layout.seed())
                                    <= estimate.sale());
            }
            var cache = game.search(choice, 500);
            require(cache.reveal(500) == 10 && cache.reveal(500) == -1);
            require(RaidTestLoot.pick(game, friend, choice).changed());
            var next = game.scan(p.x(), p.z());
            require(friend.value() == best && (next == null || next.site() != choice));
            var ore =
                    layout.sites().values().stream()
                            .filter(s -> s.kind() == Kind.SEAM)
                            .findFirst()
                            .orElseThrow();
            var assay = game.assay(ore);
            require(
                    assay != null
                            && assay.mineral()
                            && game.search(ore, 100) == null
                            && assay == game.assay(ore));
            require(
                    game.buried(ore)
                            && game.dig(ore)
                            && !game.dig(ore, RaidMission.Mining.PRESSURE)
                            && !game.buried(ore));
            require(
                    game.assay(ore) == null
                            && game.search(ore, 101).stored(10) == assay
                            && game.search(ore, 102).stored(12) != null);
            var rough = new RaidMission(layout);
            require(rough.dig(ore, RaidMission.Mining.PRESSURE) && !rough.dig(ore));
            var barrel = rough.search(ore, 200);
            require(
                    barrel.stored(10) == assay
                            && barrel.stored(12) == null
                            && barrel.reveal(200) == 10
                            && !barrel.pending());
            require(
                    RaidTestLoot.pick(game, me, ore).changed()
                            && !RaidTestLoot.pick(game, friend, ore).changed());

            var stations = new RaidRoute.Targets(layout).power();
            require(me.prime(RaidPart.BYPASS) && !me.prime(RaidPart.BYPASS));
            var a = stations.getFirst();
            var b = stations.getLast();
            require(game.interact(friend, a).changed() && game.alarm(a) && game.alarms() == 1);
            require(!game.interact(me, a).changed() && me.bypass());
            require(
                    game.interact(me, b).changed()
                            && !game.alarm(b)
                            && !me.bypass()
                            && game.alarms() == 1);
            gate(game, layout.exit(0), layout.exit(1));
            gate(game, layout.exit(2), layout.exit(0));
        }
        require(tests == 6 * 8);
        System.out.println(
                "RAID_PARTS_PASS 30 parts, "
                        + tests
                        + " shared bins, 8 scan/mine/power pairs, 16 exit boundary sets");
    }
}
