package cn.contribution.raid;

import cn.contribution.raid.world.RaidLayout;
import cn.contribution.raid.world.RaidLayout.Kind;
import cn.contribution.raid.world.RaidLayout.Theme;

/** Test fixtures use real interactions. Only a named enemy defeat is injected directly. */
final class RaidGoalChecks {
    private RaidGoalChecks() {}

    static void unlock(RaidLayout map, RaidMission run, RaidMission.Pack p) {
        for (int n = 0; n < 4 && !run.coreReady(); n++) {
            var site = run.leads().getFirst();
            if (site.kind() == Kind.TROPHY) {
                if (!run.defeated(RaidThreat.boss(map.theme()))) throw new AssertionError("boss");
            } else if (!RaidTestLoot.pick(run, p, site).changed()) throw new AssertionError(site);
        }
        if (!run.coreReady()) throw new AssertionError(map.theme() + " " + run.step());
    }

    static void verify(RaidLayout map) {
        // All 16 power/switch combinations, tested independently from the guide.
        var core = map.sites().get(map.centre());
        var targets = new RaidRoute.Targets(map);
        boolean hasPage = map.theme() == Theme.ARCHIVE;
        for (int pattern = 0; pattern < 16; pattern++) {
            var test = new RaidMission(map);
            var pack = new RaidMission.Pack(RaidAccount.Kit.FREE);
            for (var s : map.sites().values()) {
                int flag =
                        s.kind() == Kind.POWER
                                ? s.value()
                                : s.kind() == Kind.CONTROL ? s.value() < 0 ? 4 : 8 : 0;
                if ((pattern & flag) != 0 && !RaidTestLoot.pick(test, pack, s).changed())
                    throw new AssertionError(s);
            }
            boolean w = (pattern & 1) != 0,
                    e = (pattern & 2) != 0,
                    a = (pattern & 4) != 0,
                    b = (pattern & 8) != 0;
            if (test.enabled(map.exit(1)) != w
                    || test.enabled(map.exit(2)) != e
                    || !test.enabled(map.exit(0))) throw new AssertionError("Gate mapping");
            boolean expected =
                    switch (map.theme()) {
                        case DEPOT, GROVE -> w && e;
                        case FROST -> w && b;
                        case FORGE -> a && b;
                        case DUNE -> w && a || e && b;
                        case REEF -> w && b || e && a;
                        case BLOOM, ARCHIVE -> false;
                    };
            if (test.coreReady() != expected
                    || RaidTestLoot.pick(test, pack, core).changed() != expected)
                throw new AssertionError("Unlock " + pattern + " " + map.theme());
            if (!expected) {
                if (hasPage
                        && !test.leads().isEmpty()
                        && (a || b)
                        && test.leads().getFirst().role() != RaidLayout.CacheRole.COLLECTION)
                    throw new AssertionError("No archive lead");
                for (int i = 0; i < 4 && !test.coreReady(); i++) {
                    var hint = RaidRoute.CORE.next(targets, test, pack, 0, -33, -8);
                    if (hint.kind() == Kind.TROPHY) test.defeated(RaidThreat.boss(map.theme()));
                    else if (!RaidTestLoot.pick(test, pack, hint).changed())
                        throw new AssertionError(hint + " " + test.step());
                }
                if (!RaidTestLoot.pick(test, pack, core).changed())
                    throw new AssertionError("Broken route " + map.theme());
            }
            if (RaidRoute.CORE.next(targets, test, pack, 0, 0, 0).kind() != Kind.EXIT
                    || RaidTestLoot.pick(test, pack, core).changed())
                throw new AssertionError("Core repeats");
        }
        if (hasPage || map.theme() == Theme.BLOOM) {
            var test = new RaidMission(map);
            var pack = new RaidMission.Pack(RaidAccount.Kit.FREE);
            if (hasPage) {
                for (var s : map.sites().values())
                    if (s.role() == RaidLayout.CacheRole.COLLECTION)
                        RaidTestLoot.pick(test, pack, s);
            } else test.defeated(RaidThreat.boss(map.theme()));
            if (test.coreReady()) throw new AssertionError("Control bypass");
            if (!RaidTestLoot.pick(test, pack, test.leads().getFirst()).changed()
                    || !test.coreReady()) throw new AssertionError("Reverse order lost");
        }
    }
}
