package cn.contribution.raid;

import cn.contribution.raid.world.RaidLayout;
import cn.contribution.raid.world.RaidLayout.Kind;

import java.util.List;

public final class RaidMissionChecks {
    private static void check(boolean ok) {
        if (!ok) throw new AssertionError("raid mission");
    }

    private static void survey(RaidLayout map) {
        var mission = new RaidMission(map);
        var targets = new RaidRoute.Targets(map);
        check(targets.survey().size() == 12);
        var guidance = new RaidRoute.Guidance(true);
        var team = new java.util.ArrayList<RaidMission.Pack>();
        var start = map.entries(false).getFirst();
        for (int i = 0; i < 6; i++) team.add(new RaidMission.Pack(RaidAccount.Kit.FREE));
        var seen = new java.util.HashSet<RaidLayout.Spot>();
        for (int round = 0; round < 2; round++) {
            var orders = new java.util.ArrayList<RaidLayout.Site>();
            for (var player : team) {
                var target =
                        guidance.next(
                                RaidRoute.SURVEY,
                                targets,
                                mission,
                                player,
                                0,
                                start.x(),
                                start.z());
                check(target.surveyCache() && target.value() == 1 && seen.add(target.at()));
                check(
                        guidance.next(RaidRoute.SURVEY, targets, mission, player, 10, 0, 0)
                                == target);
                orders.add(target);
            }
            for (int i = 0; i < team.size(); i++) {
                var player = team.get(i);
                var site = orders.get(i);
                var chest = mission.search(site, 0);
                while (chest.reveal(100) >= 0) {}
                check(mission.transfer(player, chest, 12, chest.destination(player, 12)).changed());
                check(player.surveyed() == round && !mission.opened(site.at()));
                check(RaidTestLoot.pick(mission, player, site).changed());
                check(player.surveyed() == round + 1 && mission.opened(site.at()));
                check(!RaidTestLoot.pick(mission, player, site).changed());
            }
        }
        for (var player : team)
            check(
                    guidance.next(RaidRoute.SURVEY, targets, mission, player, 60, 0, 0).kind()
                            == Kind.EXIT);
        var another = new RaidMission.Pack(RaidAccount.Kit.FREE);
        check(
                guidance.next(RaidRoute.SURVEY, targets, mission, another, 60, 0, 0).kind()
                        == Kind.EXIT);
        var fresh = new RaidMission(map);
        var first = guidance.next(RaidRoute.PATROL, targets, fresh, another, 0, 0, 0);
        var changed = guidance.next(RaidRoute.SURVEY, targets, fresh, another, 0, 0, 0);
        check(!first.surveyCache() && changed.surveyCache());
        check(
                guidance.next(RaidRoute.SURVEY, targets, fresh, another, Integer.MAX_VALUE, 0, 0)
                                .kind()
                        == Kind.EXIT);
    }

    private static void routes(RaidLayout map) {
        var mission = new RaidMission(map);
        var targets = new RaidRoute.Targets(map);
        var me = new RaidMission.Pack(RaidAccount.Kit.FREE);
        var friend = new RaidMission.Pack(RaidAccount.Kit.FREE);
        check(
                targets.patrol().size() == 10
                        && targets.exits().size() == 3
                        && targets.power().size() == 2);
        for (var start : map.entries(true)) {
            int x = start.x(), z = start.z();
            check(RaidRoute.EXIT.next(targets, mission, me, 0, x, z).value() == 0);
            int lead = mission.returnTicks(x, z);
            check(lead >= 1800 && lead <= 20 * 215);
            check(
                    RaidRoute.CORE.next(targets, mission, me, RaidMission.LIMIT - lead, x, z)
                            == map.exit(0));
            check(
                    RaidRoute.CORE
                                    .next(targets, mission, me, RaidMission.LIMIT - lead - 1, x, z)
                                    .kind()
                            != Kind.EXIT);
            var next = RaidRoute.PATROL.next(targets, mission, me, 0, x, z);
            check(next.patrolCache());
            for (var other : targets.patrol())
                check(next.at().distance(x, z) <= other.at().distance(x, z));
            check(
                    RaidRoute.CORE.next(targets, mission, me, RaidMission.LIMIT - 1200, x, z).kind()
                            == Kind.EXIT);
        }
        if (map.theme() != RaidLayout.Theme.DEPOT) {
            check(RaidRoute.POWER.next(targets, mission, me, 0, 0, 0).kind() == Kind.POWER);
            return;
        }
        var first = RaidRoute.PATROL.next(targets, mission, me, 0, -41, 43);
        check(first.at().equals(map.local(-44, 13)));
        check(RaidTestLoot.pick(mission, friend, first).changed());
        var second = RaidRoute.PATROL.next(targets, mission, me, 0, -41, 43);
        check(first != second && RaidTestLoot.pick(mission, me, second).changed());
        check(RaidRoute.PATROL.next(targets, mission, me, 0, -41, 43).kind() == Kind.EXIT);
        var west = RaidRoute.POWER.next(targets, mission, me, 0, -41, 43);
        check(
                west.kind() == Kind.POWER
                        && west.value() == 1
                        && RaidTestLoot.pick(mission, friend, west).changed());
        check(RaidRoute.POWER.next(targets, mission, me, 0, -44, -119) == map.exit(1));
        var east = RaidRoute.CORE.next(targets, mission, me, 0, -41, 43);
        check(
                east.kind() == Kind.POWER
                        && east.value() == 2
                        && RaidTestLoot.pick(mission, me, east).changed());
        var core = RaidRoute.CORE.next(targets, mission, me, 0, 20, 0);
        check(core.kind() == Kind.CORE && RaidTestLoot.pick(mission, friend, core).changed());
        check(RaidRoute.CORE.next(targets, mission, me, 0, 119, 55) == map.exit(2));
        var full = new RaidMission(map);
        var pack = new RaidMission.Pack(RaidAccount.Kit.FREE);
        for (var site : map.sites().values())
            if (site.kind() == Kind.CACHE && !pack.full()) RaidTestLoot.pick(full, pack, site);
        check(
                pack.full()
                        && RaidRoute.CORE.next(targets, full, pack, 0, -19, 0).kind() == Kind.EXIT);
    }

    private static void groupNavigation(RaidLayout map) {
        var targets = new RaidRoute.Targets(map);
        var mission = new RaidMission(map);
        check(targets.outdoor().size() == 20 && targets.ordinary().size() == 40);
        var guidance = new RaidRoute.Guidance(true);
        var packs = new java.util.ArrayList<RaidMission.Pack>();
        var first = new java.util.ArrayList<RaidLayout.Site>();
        for (var spawn : map.entries(false)) {
            var pack = new RaidMission.Pack(RaidAccount.Kit.FREE);
            packs.add(pack);
            var target =
                    guidance.next(
                            RaidRoute.PATROL, targets, mission, pack, 0, spawn.x(), spawn.z());
            check(target.kind() == Kind.CACHE && target.value() == 0 && !first.contains(target));
            for (var candidate : targets.ordinary())
                if (!first.contains(candidate))
                    check(
                            target.at().distance(spawn.x(), spawn.z())
                                    <= candidate.at().distance(spawn.x(), spawn.z()));
            first.add(target);
        }
        var me = packs.getFirst();
        var start = map.entries(false).getFirst();
        check(start.equals(map.entries(true).getFirst()));
        // The closest two suggestions must be different supplies on this map's landing,
        // even though each theme now teaches a different path through its first shelter.
        check(first.getFirst().patrolCache());
        check(first.get(1).role() == RaidLayout.CacheRole.FIELD_KIT);
        for (int i = 0; i < 2; i++) {
            var at = first.get(i).at();
            int dx = (start.x() - at.x()) * Integer.signum(start.x());
            int dz = (start.z() - at.z()) * Integer.signum(start.z());
            check(dx > 0 && dz > 0 && dx <= 23 && dz <= 21);
        }
        check(
                guidance.next(RaidRoute.PATROL, targets, mission, me, 20, 44, -10)
                        == first.getFirst());

        // A different member can take my suggestion. This should switch mine, not duplicate it.
        var friend = packs.get(1);
        check(RaidTestLoot.pick(mission, friend, first.getFirst()).changed());
        check(
                guidance.next(RaidRoute.PATROL, targets, mission, friend, 22, 0, 0).kind()
                        == Kind.EXIT);
        var updated = guidance.next(RaidRoute.PATROL, targets, mission, me, 22, -44, 13);
        check(updated != first.getFirst() && updated.kind() == Kind.CACHE && updated.value() == 0);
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
            var selected = independent.next(RaidRoute.PATROL, targets, mission, other, 0, 44, 13);
            check(selected == RaidRoute.PATROL.next(targets, mission, other, 0, 44, 13));
        }
        for (var site : targets.outdoor())
            if (!mission.opened(site.at())) {
                if (friend.full()) check(friend.discard(0));
                check(RaidTestLoot.pick(mission, friend, site).changed());
            }
        check(
                guidance.next(RaidRoute.PATROL, targets, mission, me, 150, 0, 0).kind()
                        == Kind.CACHE);
        for (var site : targets.ordinary())
            if (!mission.opened(site.at())) {
                var other = packs.getLast();
                if (other.full()) check(other.discard(0));
                check(RaidTestLoot.pick(mission, other, site).changed());
            }
        check(guidance.next(RaidRoute.PATROL, targets, mission, me, 300, 0, 0).kind() == Kind.EXIT);
    }

    public static void main(String[] args) {
        RaidLootChecks.verify();
        RaidCacheChecks.verify();
        RaidPartChecks.check();
        RaidDecisionChecks.checkAll();
        check(RaidMission.LIMIT == 36_000 && RaidMission.EVAC_TICKS == 300);
        RaidEncounterChecks.verify();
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
        check(weapons == 18 && armors == 13 && tools == 34);
        for (var theme : RaidLayout.Theme.values())
            for (int i = 0; i < 100; i++) {
                var map = RaidLayout.create(theme, i);
                RaidGoalChecks.verify(map);
                routes(map);
                survey(map);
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
                check(
                        !RaidTestLoot.pick(a, p, core).changed()
                                && a.enabled(south)
                                && !a.enabled(north));
                var firstTimer = new RaidMission.Pack(RaidAccount.Kit.FREE);
                for (int n = 0; n < RaidMission.EVAC_TICKS; n++)
                    a.evacuate(firstTimer, south, true);
                check(
                        firstTimer.extract().reward() == 0
                                && !firstTimer.extract().note().contains("奖励"));
                for (var s : map.sites().values())
                    if (s.kind() == Kind.POWER) {
                        check(
                                RaidTestLoot.pick(a, p, s).changed()
                                        && !RaidTestLoot.pick(a, q, s).changed());
                    }
                RaidGoalChecks.unlock(map, a, p);
                check(
                        RaidTestLoot.pick(a, p, core).changed()
                                && a.offline()
                                && p.core()
                                && a.enabled(north));
                for (var s : map.sites().values())
                    if (s.kind() == Kind.CACHE && !a.opened(s.at()) && !p.full()) {
                        check(
                                RaidTestLoot.pick(a, p, s).changed()
                                        && !RaidTestLoot.pick(a, q, s).changed());
                    }
                check(
                        q.size() == 0
                                && p.full()
                                && p.size() == 10
                                && !p.discard(10)
                                && p.discard(8));
                check(p.consume(Goods.FLASH) && !p.consume(Goods.FLASH) && !p.consume(Goods.DECOY));
                for (int n = 0; n < 299; n++) check(!a.evacuate(p, south, true));
                check(!a.evacuate(p, null, false) && p.evacuation() == 0);
                try {
                    p.extract();
                    throw new AssertionError("short evacuation");
                } catch (IllegalStateException expected) {
                }
                check(!a.evacuate(p, south, true));
                for (int n = 0; n < 199; n++) check(!a.evacuate(p, north, true));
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
        System.out.println("Raid mission: 800 paired sessions passed");
    }
}
