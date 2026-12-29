package cn.contribution.raid;

import java.util.UUID;

/** Small paired input traces verify decisions that must differ before attack damage is applied. */
final class RaidDecisionChecks {
    private RaidDecisionChecks() {}

    private static void check(boolean value) {
        if (!value) throw new AssertionError("Raid technique invariant");
    }

    private static void weapons() {
        var a = new UUID(0, 1);
        var b = new UUID(0, 2);
        for (int gap = 12; gap < 180; gap++) {
            var siphon = new RaidWeaponState();
            var echo = new RaidWeaponState();
            var arc = new RaidWeaponState();
            check(!siphon.pair(a, 1, 60) && !echo.pair(a, 1, 160) && arc.mark(a, 1, 80) == null);
            check(siphon.pair(a, 1 + gap, 60) == (gap < 60));
            check(echo.pair(a, 1 + gap, 160) == (gap < 160));
            check(a.equals(arc.mark(b, 1 + gap, 80)) == (gap < 80));
            check(!siphon.pair(b, 13 + gap, 60));
            var forge = new RaidWeaponState();
            check(forge.heat(10) == 1 && !forge.armed(10, Goods.FORGE));
            check(forge.heat(10 + gap) == (gap < 120 ? 2 : 1));
            check(forge.armed(10 + gap, Goods.FORGE) == (gap < 120));
            forge.cool(10 + gap, 120);
            check(
                    !forge.armed(10 + gap, Goods.FORGE)
                            && forge.heat(129 + gap) == 0
                            && forge.heat(130 + gap) == 1);
        }
        var state = new RaidWeaponState();
        check(!state.pair(a, 0, 60) && state.pair(a, 13, 60) && !state.pair(a, 26, 60));
        state.armStep(40);
        check(state.armed(99, Goods.GALE) && !state.armed(100, Goods.GALE));
        state.cool(100, 100);
        state.armStep(199);
        check(!state.armed(200, Goods.GALE) && state.seconds(199) == 1);
        state.armStep(200);
        check(state.armed(200, Goods.GALE));
        var heat = new RaidWeaponState();
        heat.heat(0);
        heat.heat(50);
        heat.heat(155);
        check(heat.armed(169, Goods.FORGE) && !heat.armed(170, Goods.FORGE));
    }

    private static void outfits() {
        for (int angle = 0; angle < 360; angle++) {
            double f = Math.toRadians(angle), x = Math.cos(f), z = Math.sin(f);
            check(RaidFormation.covers(x, z, 5 * x, 5 * z, 0, 0, true));
            check(!RaidFormation.covers(x, z, -5 * x, -5 * z, 0, 0, true));
            check(!RaidFormation.covers(x, z, -z, x, 0, 0, true));
            check(RaidFormation.covers(x, z, 5 * x, 5 * z, -2 * x, -2 * z, false));
            check(!RaidFormation.covers(x, z, 5 * x, 5 * z, 2 * x, 2 * z, false));
            check(
                    !RaidFormation.covers(
                            x, z, 5 * x, 5 * z, -2 * x - z * 1.4, -2 * z + x * 1.4, false));
            check(!RaidFormation.covers(x, z, 5 * x, 5 * z, -3.05 * x, -3.05 * z, false));
        }
        for (int owner = 1; owner <= 40; owner++)
            for (int target = 0; target <= 40; target++) {
                float from = owner * .5F, to = target * .5F;
                float paid = RaidFormation.transfer(from, to, 20, true);
                check(paid >= 0 && paid <= 4 && to + paid <= 20 && (paid == 0 || from - paid >= 6));
                check(paid == 0 || to > 0);
                check(RaidFormation.transfer(from, to, 20, false) == 0);
            }
        double total = 0;
        for (int i = 0; i < 12; i++) total = RaidFormation.stride(total, 6.25, 0, true);
        check(total == 30 && RaidFormation.stride(total, 4, 0, true) == 30);
        check(
                RaidFormation.stride(8, 400, 0, true) == 8
                        && RaidFormation.stride(8, 9, 3, true) == 8
                        && RaidFormation.stride(8, 9, 0, false) == 8);
        int active = 0, skills = 0;
        for (var g : Goods.values()) {
            if (RaidOutfit.manual(g)) {
                check(g.type == Goods.Type.ARMOR && g.use.contains("潜行右键终端"));
                active++;
            }
            if (RaidWeapons.manual(g)) {
                check(g.type == Goods.Type.WEAPON && !g.ranged() && g.use.contains("右键"));
                skills++;
            }
        }
        check(active == 5 && skills == 3);
    }

    static void checkAll() {
        weapons();
        outfits();
        System.out.println(
                "RAID_DECISIONS_PASS 168 intervals, 360 headings, 1640 transfer pairs, 3 weapon and"
                        + " 5 armor inputs");
    }
}
