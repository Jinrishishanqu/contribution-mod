package cn.contribution.raid;

import cn.contribution.raid.world.RaidLayout;
import cn.contribution.raid.world.RaidLayout.Kind;

import java.util.List;

public final class RaidMissionChecks {
    private static void check(boolean ok) {
        if (!ok) throw new AssertionError("raid mission");
    }

    private static void routes(RaidLayout map) {
        var mission = new RaidMission(map);
        var targets = new RaidRoute.Targets(map);
        var me = new RaidMission.Pack(RaidAccount.Kit.FREE);
        var friend = new RaidMission.Pack(RaidAccount.Kit.FREE);
        check(
                targets.patrol().size() == 4
                        && targets.exits().size() == 3
                        && targets.power().size() == 2);
        for (var start : RaidLayout.ENTRIES) {
            int x = start.x(), z = start.z();
            check(RaidRoute.EXIT.next(targets, mission, me, 0, x, z).value() == 0);
            var next = RaidRoute.PATROL.next(targets, mission, me, 0, x, z);
            check(next.patrolCache() && Math.signum(x) == Math.signum(next.at().x()));
            check(
                    RaidRoute.CORE.next(targets, mission, me, RaidMission.LIMIT - 1200, x, z).kind()
                            == Kind.EXIT);
        }
        var first = RaidRoute.PATROL.next(targets, mission, me, 0, -41, 43);
        check(first.at().equals(new RaidLayout.Spot(-44, 13)));
        check(mission.interact(friend, first).changed());
        var second = RaidRoute.PATROL.next(targets, mission, me, 0, -41, 43);
        check(first != second && mission.interact(me, second).changed());
        check(RaidRoute.PATROL.next(targets, mission, me, 0, -41, 43).kind() == Kind.EXIT);
        var west = RaidRoute.POWER.next(targets, mission, me, 0, -41, 43);
        check(
                west.kind() == Kind.POWER
                        && west.value() == 1
                        && mission.interact(friend, west).changed());
        check(RaidRoute.POWER.next(targets, mission, me, 0, 0, -43).at().z() == -49);
        var east = RaidRoute.CORE.next(targets, mission, me, 0, -41, 43);
        check(
                east.kind() == Kind.POWER
                        && east.value() == 2
                        && mission.interact(me, east).changed());
        var core = RaidRoute.CORE.next(targets, mission, me, 0, 20, 0);
        check(core.kind() == Kind.CORE && mission.interact(friend, core).changed());
        check(RaidRoute.CORE.next(targets, mission, me, 0, 32, 0).at().x() == 49);
        var full = new RaidMission(map);
        var pack = new RaidMission.Pack(RaidAccount.Kit.FREE);
        for (var site : map.sites().values())
            if (site.kind() == Kind.CACHE && !pack.full()) full.interact(pack, site);
        check(
                pack.full()
                        && RaidRoute.CORE.next(targets, full, pack, 0, -19, 0).kind() == Kind.EXIT);
    }

    private static void groupNavigation(RaidLayout map) {
        var targets = new RaidRoute.Targets(map);
        var mission = new RaidMission(map);
        check(targets.outdoor().size() == 8 && targets.ordinary().size() == 14);
        var guidance = new RaidRoute.Guidance(true);
        var packs = new java.util.ArrayList<RaidMission.Pack>();
        var first = new java.util.ArrayList<RaidLayout.Site>();
        for (var spawn : RaidLayout.COOPERATIVE) {
            var pack = new RaidMission.Pack(RaidAccount.Kit.FREE);
            packs.add(pack);
            var target =
                    guidance.next(
                            RaidRoute.PATROL, targets, mission, pack, 0, spawn.x(), spawn.z());
            check(target.outdoorCache() && !first.contains(target));
            first.add(target);
        }
        var me = packs.getFirst();
        check(first.getFirst().at().equals(new RaidLayout.Spot(-44, 13)));
        check(first.get(1).at().equals(new RaidLayout.Spot(-15, 34)));
        check(
                guidance.next(RaidRoute.PATROL, targets, mission, me, 20, 44, -10)
                        == first.getFirst());

        // A different member can take my suggestion. This should switch mine, not duplicate it.
        var friend = packs.get(1);
        check(mission.interact(friend, first.getFirst()).changed());
        check(
                guidance.next(RaidRoute.PATROL, targets, mission, friend, 22, 0, 0).kind()
                        == Kind.EXIT);
        var updated = guidance.next(RaidRoute.PATROL, targets, mission, me, 22, -44, 13);
        check(updated != first.getFirst() && updated.outdoorCache());
        check(guidance.next(RaidRoute.POWER, targets, mission, me, 23, 0, 0).kind() == Kind.POWER);
        check(
                guidance.next(
                                        RaidRoute.PATROL,
                                        targets,
                                        mission,
                                        me,
                                        RaidMission.LIMIT - 1200,
                                        0,
                                        0)
                                .kind()
                        == Kind.EXIT);
        var independent = new RaidRoute.Guidance(false);
        for (var other : packs.subList(2, 6)) {
            check(
                    independent
                            .next(RaidRoute.PATROL, targets, mission, other, 0, 44, 13)
                            .at()
                            .equals(new RaidLayout.Spot(44, 13)));
        }
        for (var site : targets.outdoor())
            if (!mission.opened(site.at())) check(mission.interact(friend, site).changed());
        check(
                guidance.next(RaidRoute.PATROL, targets, mission, me, 150, 0, 0).kind()
                        == Kind.CACHE);
        for (var site : targets.ordinary())
            if (!mission.opened(site.at()))
                check(mission.interact(packs.getLast(), site).changed());
        check(guidance.next(RaidRoute.PATROL, targets, mission, me, 300, 0, 0).kind() == Kind.EXIT);
    }

    public static void main(String[] args) {
        RaidLootChecks.verify();
        int weapons = 0, armors = 0, tools = 0;
        for (var g : Goods.values()) {
            if (g.price == 0) continue;
            if (g.price <= g.sale) throw new AssertionError("arbitrage " + g);
            var kit = RaidAccount.Kit.FREE.toggle(g);
            var pack = new RaidMission.Pack(kit);
            if (!kit.equals(RaidAccount.Kit.decode(kit.encode())))
                throw new AssertionError("kit encoding");
            check(kit.replacementCost() == g.price && kit.risk().contains(String.valueOf(g.price)));
            switch (g.type) {
                case WEAPON -> {
                    weapons++;
                    check(kit.weapon() == g && !pack.consume(g));
                }
                case ARMOR -> {
                    armors++;
                    check(kit.armor() == g && kit.capacity() == (g == Goods.SCOUT ? 14 : 10));
                }
                case TOOL -> {
                    tools++;
                    check(pack.consume(g) && !pack.consume(g));
                }
                default -> throw new AssertionError();
            }
        }
        check(weapons == 10 && armors == 4 && tools == 15);
        for (var theme : RaidLayout.Theme.values())
            for (int i = 0; i < 100; i++) {
                var map = RaidLayout.create(theme, i);
                routes(map);
                groupNavigation(map);
                var a = new RaidMission(map);
                var p =
                        new RaidMission.Pack(
                                new RaidAccount.Kit(List.of(Goods.FLASH, Goods.RUNNER)));
                var q = new RaidMission.Pack(RaidAccount.Kit.FREE);
                var south =
                        map.sites().values().stream()
                                .filter(s -> s.kind() == Kind.EXIT && s.value() == 0)
                                .findFirst()
                                .orElseThrow();
                var north =
                        map.sites().values().stream()
                                .filter(s -> s.kind() == Kind.EXIT && s.value() == 1)
                                .findFirst()
                                .orElseThrow();
                var core =
                        map.sites().values().stream()
                                .filter(s -> s.kind() == Kind.CORE)
                                .findFirst()
                                .orElseThrow();
                check(!a.interact(p, core).changed() && a.enabled(south) && !a.enabled(north));
                var firstTimer = new RaidMission.Pack(RaidAccount.Kit.FREE);
                for (int n = 0; n < RaidMission.EVAC_TICKS; n++)
                    a.evacuate(firstTimer, south, true);
                check(
                        firstTimer.extract().reward() == 0
                                && !firstTimer.extract().note().contains("奖励"));
                for (var s : map.sites().values())
                    if (s.kind() == Kind.POWER) {
                        check(a.interact(p, s).changed() && !a.interact(q, s).changed());
                    }
                check(a.interact(p, core).changed() && a.offline() && p.core() && a.enabled(north));
                for (var s : map.sites().values())
                    if (s.kind() == Kind.CACHE && !p.full()) {
                        check(a.interact(p, s).changed() && !a.interact(q, s).changed());
                    }
                check(
                        q.size() == 0
                                && p.full()
                                && p.size() == 10
                                && !p.discard(10)
                                && p.discard(8));
                check(p.consume(Goods.FLASH) && !p.consume(Goods.FLASH) && !p.consume(Goods.DECOY));
                for (int n = 0; n < 99; n++) check(!a.evacuate(p, south, true));
                check(!a.evacuate(p, null, false) && p.evacuation() == 0);
                try {
                    p.extract();
                    throw new AssertionError("short evacuation");
                } catch (IllegalStateException expected) {
                }
                check(!a.evacuate(p, south, true));
                for (int n = 0; n < 99; n++) check(!a.evacuate(p, north, true));
                check(a.evacuate(p, north, true));
                var report = p.extract();
                check(
                        report.cargo().size() == 9
                                && report.reward() == 120
                                && report.note().contains("行动奖励 +120")
                                && report.value() == p.value());
            }
        check(RaidSession.bearing(0, 10, 0).equals("↑"));
        check(RaidSession.bearing(0, 10, 180).equals("↓"));
        check(RaidSession.bearing(-10, 0, 0).equals("→"));
        System.out.println("Raid mission: 300 paired sessions passed");
    }
}
