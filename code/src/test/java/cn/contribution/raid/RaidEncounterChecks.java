package cn.contribution.raid;

import cn.contribution.raid.world.RaidLayout;

import java.util.EnumSet;

final class RaidEncounterChecks {
    private static void check(boolean pass, Object label) {
        if (!pass) throw new AssertionError(label);
    }

    static void verify() {
        RaidCounterChecks.verify();
        RaidVarietyChecks.verify();
        var unique = EnumSet.noneOf(Goods.class);
        var attacks = EnumSet.noneOf(RaidStrike.class);
        var tips = new java.util.HashSet<String>();
        for (var theme : RaidLayout.Theme.values()) {
            var roster = RaidCast.roster(theme);
            var shapes = EnumSet.noneOf(RaidThreat.Body.class);
            var habits = EnumSet.noneOf(RaidThreat.Habit.class);
            check(roster.size() == 11, theme);
            for (var enemy : roster) {
                check(enemy.theme == theme, enemy);
                check(shapes.add(enemy.body), "same body " + enemy);
                check(habits.add(enemy.habit), "same habit " + enemy);
                if (enemy.boss() || enemy == roster.get(3))
                    check(unique.add(enemy.relic) && enemy.relic.type == Goods.Type.RELIC, enemy);
                else check(enemy.relic == roster.get(3).relic, enemy);
                for (int n = 1; n <= 6; n++)
                    check(enemy.hp(n) <= 105 && enemy.hp(n) >= 22 && enemy.stagger(n) >= 6, enemy);
                check(
                        !enemy.firstMove.isBlank()
                                && enemy.firstMove.length() <= 11
                                && tips.add(enemy.firstMove)
                                && enemy.mechanic().startsWith(enemy.firstMove + "，"),
                        enemy);
                check(!enemy.mechanic().isBlank() && enemy.cooldown() >= 90, enemy);
                check(enemy.skill(0) == enemy.skill(2) && enemy.skill(1) == enemy.skill(3), enemy);
                check(enemy.boss() == (enemy.skill(0) != enemy.skill(1)), enemy);
                check(attacks.add(enemy.skill(0)), enemy);
                if (enemy.boss()) check(attacks.add(enemy.skill(1)), enemy);
            }
            var draws = new java.util.HashMap<RaidCast, Integer>();
            int runs = 33600;
            for (int i = 0; i < runs; i++) {
                var draw = RaidCast.draw(theme, i);
                check(
                        draw.equals(RaidCast.draw(theme, i))
                                && draw.west() != draw.east()
                                && roster.containsAll(draw.present()),
                        theme);
                draws.merge(draw, 1, Integer::sum);
            }
            var count = draws.values().stream().mapToInt(i -> i).summaryStatistics();
            check(
                    draws.size() == 168 && count.getMin() >= 136 && count.getMax() <= 268,
                    theme + " " + count);
            var seen = EnumSet.noneOf(RaidThreat.class);
            for (int seed = 282; seen.size() < 11 || seed < 285; seed++) {
                check(seed < 382, theme);
                var map = RaidLayout.create(theme, seed);
                var mission = new RaidMission(map);
                var cast = mission.cast;
                seen.addAll(cast.present());
                check(cast.equals(RaidCast.draw(theme, map.seed())), theme);
                for (var enemy : roster)
                    if (!cast.contains(enemy))
                        check(!mission.defeated(enemy) && !mission.down(enemy), enemy);
                var full = new RaidMission.Pack(RaidAccount.Kit.FREE);
                var buyer = new RaidMission.Pack(RaidAccount.Kit.FREE);
                for (var site : map.sites().values())
                    if (site.kind() == RaidLayout.Kind.CACHE && !full.full())
                        RaidTestLoot.pick(mission, full, site);
                check(full.full(), theme);
                for (var site : map.sites().values()) {
                    if (site.kind() != RaidLayout.Kind.TROPHY) continue;
                    boolean boss = site.value() == 1;
                    var first = seed % 2 == 0 ? cast.east() : cast.west();
                    var enemy =
                            boss ? cast.boss() : first == cast.east() ? cast.west() : cast.east();
                    check(!RaidTestLoot.pick(mission, buyer, site).changed(), site);
                    if (!boss) {
                        check(!mission.defeated(first) && !mission.unlocked(site), theme);
                        check(
                                mission.down(first)
                                        && !mission.defeated(first)
                                        && !mission.unlocked(site),
                                first);
                        check(!RaidTestLoot.pick(mission, buyer, site).changed(), theme);
                    }
                    check(
                            mission.defeated(enemy)
                                    && mission.down(enemy)
                                    && mission.unlocked(site),
                            theme);
                    check(
                            !mission.defeated(enemy)
                                    && !RaidTestLoot.pick(mission, full, site).changed()
                                    && !mission.opened(site.at()),
                            theme);
                    check(
                            RaidTestLoot.pick(mission, buyer, site).changed()
                                    && !RaidTestLoot.pick(mission, buyer, site).changed(),
                            site);
                    check(buyer.cargo().getLast() == enemy.relic, theme);
                }
                check(buyer.size() == 2, theme);
            }
        }
        check(
                unique.size() == 32
                        && RaidThreat.values().length == 88
                        && attacks.size() == RaidStrike.values().length
                        && attacks.size() == 112,
                "encounter coverage");
        for (var spell : attacks) {
            for (int angle = 0; angle < 360; angle += 5) {
                double dx = 3 * Math.cos(Math.toRadians(angle)),
                        dz = 3 * Math.sin(Math.toRadians(angle));
                var aim = spell.aim(-124, 81, 355, -124 + dx, 355 + dz);
                double yaw = Math.toRadians(RaidStrike.yaw(dx, dz));
                check(
                        Math.abs(3 * Math.sin(yaw) + dx) < .0001
                                && Math.abs(3 * Math.cos(yaw) - dz) < .0001,
                        "yaw " + angle);
                check(aim.hits(-124 + dx, 81, 355 + dz), spell);
                check(!aim.hits(-124 + dx, 84, 355 + dz), spell);
                check(!aim.hits(-124, 81, 379), spell);
                int[] count = {0};
                aim.outline(
                        (x, y, z) -> {
                            check(Double.isFinite(x + y + z), spell);
                            count[0]++;
                        });
                check(count[0] >= 12 && count[0] <= 24, spell);
                boolean dodge = false;
                for (int i = 0; i < 16; i++) {
                    double a = i * Math.PI / 8;
                    if (!aim.hits(-124 + dx + 3.5 * Math.cos(a), 81, 355 + dz + 3.5 * Math.sin(a)))
                        dodge = true;
                }
                check(dodge, spell);
            }
        }
        var ring = RaidStrike.ECLIPSE.aim(0, 81, 0, 1, 0);
        check(!ring.hits(0, 81, 0) && ring.hits(2, 81, 0) && !ring.hits(8, 81, 0), "ring");
        var fan = RaidStrike.FURNACE.aim(0, 81, 0, 4, 0);
        check(fan.hits(4, 81, 0) && !fan.hits(-4, 81, 0) && !fan.hits(1, 81, 4), "fan");
        System.out.println(
                "RAID_ENCOUNTER_PASS 8 x 168 draws, 32 relics, 112 attacks x 72 headings, full"
                        + " packs and repeat claims");
    }
}
