package cn.contribution.raid;

import static cn.contribution.raid.RaidStrike.*;
import static cn.contribution.raid.RaidThreat.*;

import java.util.HashSet;

/** Boundary cases independent of client timing or the quality of the arena generated. */
final class RaidCounterChecks {
    private static void check(boolean condition, Object key) {
        if (!condition) throw new AssertionError(key);
    }

    static void verify() {
        var rhythms = new HashSet<String>();
        var advice = new HashSet<String>();
        for (var foe : RaidThreat.values()) {
            check(rhythms.add(foe.windup() + " " + foe.cooldown() + " " + foe.stagger(1)), foe);
            check(advice.add(foe.mechanic()), foe);
            check(foe.windup() >= 40 && foe.windup() % 5 == 0 && foe.cooldown() % 5 == 0, foe);
            check(
                    foe.stagger(1) <= 11
                            && foe.stagger(6) - foe.stagger(1) == (foe.boss() ? 10 : 5),
                    foe);
            for (int i = 0; i < 2; i++) {
                boolean angry = i == 1;
                boolean always =
                        switch (foe) {
                            case DYNAMO,
                                    BELLOWS,
                                    SNAP,
                                    REGENT,
                                    ANGLER,
                                    TURTLE,
                                    VIXEN,
                                    ARCHIVIST,
                                    PALIMPSEST,
                                    ASTROLABE ->
                                    true;
                            default -> false;
                        };
                boolean angerChain =
                        switch (foe) {
                            case GANTRY, ICECLAW, AURORA, CRUCIBLE, POLLEN, STINGER, TAIKO -> true;
                            default -> false;
                        };
                var logic = new RaidTactics();
                if (foe != SMITH)
                    check(
                            logic.combo(foe, foe.opener, angry, 0)
                                    == (always || angerChain && angry),
                            foe);
                if (foe.boss()) check(!logic.combo(foe, foe.finisher, angry, 0), foe);
                int length = foe.followTicks(angry);
                check(
                        always || angerChain || foe == SOLSTICE || foe == SMITH
                                ? length >= 35 && length % 5 == 0
                                : length == 0,
                        foe);
                if (always) check(RaidTactics.next(foe, 1, 1, false) == foe.opener, foe);
            }
        }
        check(
                RaidTactics.atRange(UNLOAD, 16) == UNLOAD
                        && RaidTactics.atRange(UNLOAD, 16.01) == TRACK,
                "track");
        check(
                RaidTactics.atRange(ICE, 16) == ICE && RaidTactics.atRange(ICE, 16.01) == SLEET,
                "ice");
        check(
                RaidTactics.atRange(ECLIPSE, 4) == ECLIPSE
                        && RaidTactics.atRange(ECLIPSE, 3.99) == SPEAR,
                "spear");
        check(
                WARDEN.recovery(THORN, false) >= 45 && HERBALIST.recovery(NETTLE, false) >= 45,
                "return and trample");
        check(
                WARDEN.recovery(SEEDS, false) == 20 && ARCHIVIST.recovery(FOLD, true) == 30,
                "other recoveries");
        furnace();
        pursuit();
        arrows();
        for (var spell : RaidStrike.values()) {
            for (int mask = 0; mask < 4; mask++)
                check(
                        RaidTactics.ride(spell, (mask & 1) != 0, (mask & 2) != 0)
                                == (mask == 3
                                        && java.util.EnumSet.of(
                                                        UNDERTOW,
                                                        RIPPLE,
                                                        DYNAMO_OPEN,
                                                        ANGLER_RETURN,
                                                        URNS_OPEN,
                                                        GLOBE_OPEN)
                                                .contains(spell)),
                        spell);
            var centered = spell.aim(0, 0, 0, 0, -3);
            check(
                    RaidTactics.rebound(centered, 0, 0, 0, 0)
                            == (spell == FOLD
                                    || spell == INK
                                    || spell == SNAP_RETURN
                                    || spell == PALIMPSEST_RETURN),
                    spell);
            check(!RaidTactics.rebound(centered, 1, 0, 0, 0), "reflection on hit");
            check(
                    !RaidTactics.rebound(spell.aim(0, 0, 0, 4, -4), 0, 0, 0, 0),
                    "reflection outside");
        }
        System.out.println(
                "RAID_COUNTER_PASS 88 tempos, 6 furnace curves, wall resets, 51840 arrows, 448 tide"
                        + " inputs, 72 reflections");
    }

    private static void furnace() {
        for (int pumps = 0; pumps <= 2; pumps++) {
            for (int phase = 0; phase < 2; phase++) {
                var logic = new RaidTactics();
                boolean angry = phase == 1;
                int every = pumps == 0 ? angry ? 1 : 2 : angry ? 2 : 3;
                for (int turn = 1; turn <= 12; turn++) {
                    check(
                            logic.combo(SMITH, FURNACE, angry, pumps)
                                    == (pumps != 2 && turn % every == 0),
                            turn);
                    check(logic.heat() == (pumps == 2 ? 0 : turn % every * (phase + 1)), turn);
                }
                check(
                        RaidTactics.next(SMITH, 1, pumps, false) == (pumps == 2 ? CINDER : FURNACE),
                        pumps);
                logic.combo(SMITH, FURNACE, false, 0);
                check(logic.heat() == 1, pumps);
                logic.interrupted();
                check(logic.heat() == 0, pumps);
            }
        }
        var middle = new RaidTactics();
        middle.combo(SMITH, FURNACE, false, 0);
        check(
                !middle.combo(SMITH, FURNACE, false, 1) && middle.heat() == 2,
                "pump started during charge");
        check(!middle.combo(SMITH, FURNACE, true, 2) && middle.heat() == 0, "two pumps");
    }

    private static void pursuit() {
        var chase = new RaidTactics();
        check(!chase.lost(0, false) && !chase.lost(5, false), "pillar");
        check(
                !chase.lost(10, true) && !chase.lost(15, false) && !chase.lost(20, false),
                "visibility reset");
        check(chase.lost(25, false), "ten ticks occluded");
        chase.interrupted();
        check(!chase.lost(100, false), "new encounter");
        check(RaidTactics.next(WATCHMAN, 1, 0, false) == LANTERNS, "lock");
        check(RaidTactics.next(WATCHMAN, 0, 0, true) == PETALS, "follow");
    }

    private static void arrows() {
        for (int yaw = 0; yaw < 360; yaw += 5) {
            for (int offset = -180; offset < 180; offset++) {
                double a = Math.toRadians(yaw + offset);
                double x = Math.sin(a) * 2.7, z = -Math.cos(a) * 2.7;
                check(RaidTactics.shielded(yaw, x, z, false) == (Math.abs(offset) <= 60), offset);
                check(RaidTactics.shielded(yaw, x, z, true) == (Math.abs(offset) <= 90), offset);
            }
        }
        check(!RaidTactics.shielded(0, 0, 0, true), "plunging shot");
    }
}
