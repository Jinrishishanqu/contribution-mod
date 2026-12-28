package cn.contribution.raid;

import cn.contribution.raid.world.RaidLayout;
import cn.contribution.raid.world.RaidLayout.Kind;

import java.util.Arrays;
import java.util.List;
import java.util.Random;

/** Physical slots may have holes. Count real moves in both directions, including swaps. */
final class RaidCacheChecks {
    private static void check(boolean ok) {
        if (!ok) throw new AssertionError("Shared loot invariant");
    }

    private static int[] census(RaidCache cache, RaidMission.Pack... packs) {
        int[] goods = new int[Goods.values().length];
        for (int i = 0; i < RaidCache.SLOTS; i++) {
            var g = cache.stored(i);
            if (g != null) goods[g.ordinal()]++;
        }
        for (var pack : packs) {
            check(pack.size() == pack.cargo().size() && pack.size() <= pack.kit().capacity());
            for (var g : pack.cargo()) goods[g.ordinal()]++;
        }
        return goods;
    }

    static void verify() {
        var random = new Random(38072);
        int swaps = 0;
        for (var theme : RaidLayout.Theme.values()) {
            var layout = RaidLayout.create(theme, 826921);
            var mission = new RaidMission(layout);
            var a = new RaidMission.Pack(RaidAccount.Kit.FREE);
            var b = new RaidMission.Pack(new RaidAccount.Kit(List.of(Goods.SCOUT)));
            var site =
                    layout.sites().values().stream()
                            .filter(RaidLayout.Site::patrolCache)
                            .findFirst()
                            .orElseThrow();
            for (var bin : layout.sites().values()) {
                if (bin.kind() != Kind.CACHE && bin.kind() != Kind.LOFT) continue;
                for (int i = 0; i < 256; i++) {
                    var sample =
                            new RaidCache(bin, RaidMission.loot(i, bin.at(), bin.value()), i, 0);
                    var seen = java.util.EnumSet.noneOf(Goods.class);
                    int slot;
                    while ((slot = sample.reveal(80)) >= 0) check(seen.add(sample.stored(slot)));
                    check(seen.size() >= 2 && seen.size() <= 4);
                }
            }
            var core = layout.sites().get(layout.centre());
            check(mission.search(core, 0) == null);
            check(!mission.interact(a, site).changed());
            var barrel = mission.search(site, 2);
            check(barrel != null && barrel == mission.search(site, 8));
            check(a.size() == 0 && !mission.opened(site.at()));
            check(barrel.reveal(2) == 10 && barrel.reveal(14) < 0);
            check(!mission.transfer(a, barrel, 12, 27).changed());
            check(barrel.reveal(15) == 12);
            while (barrel.reveal(100) >= 0) {}
            check(!barrel.pending() && barrel.reveal(500) < 0);
            var original = barrel.stored(10);
            check(mission.transfer(a, barrel, 10, 5).changed() && !mission.opened(site.at()));
            check(mission.transfer(a, barrel, 5, 52).changed() && a.item(25) == original);
            check(!mission.transfer(b, barrel, 5, 27).changed() && mission.opened(site.at()));
            check(mission.transfer(a, barrel, 52, 1).changed() && a.size() == 0);
            check(mission.transfer(b, barrel, 1, 37).changed() && b.item(10) == original);
            for (var other : layout.sites().values()) {
                if (other.kind() != Kind.CACHE || other.value() == 2 || other == site) continue;
                if (!a.full()) check(RaidTestLoot.pick(mission, a, other).changed());
                else if (!b.full()) check(RaidTestLoot.pick(mission, b, other).changed());
            }
            check(a.size() == 10 && b.size() == 14);
            check(!mission.transfer(a, barrel, 12, 52).changed());
            var expected = census(barrel, a, b);
            check(mission.transfer(a, barrel, 12, 27).changed());
            for (int i = 0; i < 4096; i++) {
                var bag = random.nextBoolean() ? a : b;
                int from = random.nextInt(-2, 56);
                int to =
                        random.nextBoolean()
                                ? barrel.destination(bag, from)
                                : random.nextInt(-2, 56);
                if (mission.transfer(bag, barrel, from, to).changed()) swaps++;
                check(Arrays.equals(expected, census(barrel, a, b)));
            }
            var guard = new RaidMission(layout);
            RaidMission.Pack p = new RaidMission.Pack(RaidAccount.Kit.FREE);
            RaidGoalChecks.unlock(layout, guard, p);
            var vault = guard.search(core, 20);
            check(vault.reveal(20) == 10 && !guard.offline());
            check(guard.transfer(p, vault, 10, 51).changed() && guard.offline() && p.core());
            check(guard.transfer(p, vault, 51, 10).changed());
            var other = new RaidMission.Pack(RaidAccount.Kit.FREE);
            check(guard.transfer(other, vault, 10, 28).changed() && !other.core());
            check(guard.search(core, 140) == vault && vault.reveal(140) < 0);
        }
        check(swaps > 1000);
        System.out.println(
                "RAID_CACHE_PASS 32768 paired attempts, "
                        + swaps
                        + " transfers, objective once, 10/14 slots");
    }
}
