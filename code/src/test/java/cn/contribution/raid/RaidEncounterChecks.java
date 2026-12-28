package cn.contribution.raid;

import cn.contribution.raid.world.RaidLayout;

import java.util.EnumSet;

final class RaidEncounterChecks {
    private static void check(boolean pass, Object label) {
        if (!pass) throw new AssertionError(label);
    }

    static void verify() {
        var unique = EnumSet.noneOf(Goods.class);
        var attacks = EnumSet.noneOf(RaidStrike.class);
        for (var theme : RaidLayout.Theme.values()) {
            var map = RaidLayout.create(theme, 282);
            var mission = new RaidMission(map);
            var full = new RaidMission.Pack(RaidAccount.Kit.FREE);
            var buyer = new RaidMission.Pack(RaidAccount.Kit.FREE);
            for (var site : map.sites().values())
                if (site.kind() == RaidLayout.Kind.CACHE && !full.full())
                    RaidTestLoot.pick(mission, full, site);
            check(full.full(), theme);
            for (var site : map.sites().values()) {
                if (site.kind() != RaidLayout.Kind.TROPHY) continue;
                var enemy = site.value() == 1 ? RaidThreat.boss(theme) : RaidThreat.elite(theme);
                check(enemy.theme == theme && enemy.boss() == (site.value() == 1), theme);
                check(!RaidTestLoot.pick(mission, buyer, site).changed(), site);
                if (!enemy.boss()) {
                    check(!mission.defeated(enemy) && !mission.unlocked(site), theme);
                    check(!RaidTestLoot.pick(mission, buyer, site).changed(), theme);
                }
                check(mission.defeated(enemy) && mission.unlocked(site), theme);
                check(
                        !mission.defeated(enemy)
                                && !RaidTestLoot.pick(mission, full, site).changed()
                                && !mission.opened(site.at()),
                        theme);
                check(
                        RaidTestLoot.pick(mission, buyer, site).changed()
                                && !RaidTestLoot.pick(mission, buyer, site).changed(),
                        site);
                check(
                        buyer.cargo().getLast() == enemy.relic
                                && unique.add(enemy.relic)
                                && enemy.relic.type == Goods.Type.RELIC,
                        theme);
                for (int n = 1; n <= 6; n++)
                    check(enemy.hp(n) <= 105 && enemy.hp(n) >= 24 && enemy.stagger(n) >= 6, theme);
                check(!enemy.mechanic().isBlank() && enemy.cooldown() >= 90, enemy);
                check(enemy.skill(0) == enemy.skill(2) && enemy.skill(1) == enemy.skill(3), enemy);
                check(enemy.boss() == (enemy.skill(0) != enemy.skill(1)), enemy);
                attacks.add(enemy.skill(0));
                attacks.add(enemy.skill(1));
            }
            check(buyer.size() == 2, theme);
        }
        check(
                unique.size() == RaidThreat.values().length
                        && attacks.size() == RaidStrike.values().length
                        && unique.size() == 16
                        && attacks.size() == 24,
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
                "RAID_ENCOUNTER_PASS 8 pairs, 16 unique relics, 24 attacks x 72 headings, full"
                        + " packs and repeat claims");
    }
}
