package cn.contribution.raid;

import static cn.contribution.raid.RaidThreat.*;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.UUID;

/** Paired input trials: preserve angle and range, change only the attempted response. */
final class RaidVarietyChecks {
    private static final UUID ONE = new UUID(1, 1);
    private static final UUID TWO = new UUID(2, 2);

    private RaidVarietyChecks() {}

    private static void expect(boolean ok, Object what) {
        if (!ok) throw new AssertionError(what);
    }

    private static void extraCounters() {
        var response = new RaidResponse();
        final int at = 65;
        for (int example = 0; example < 7; example++) {
            response.begin(WAX, WAX.opener, at);
            expect(!response.sampling(at - 15) && response.sampling(at - 10), "sprint window");
            for (int i = 0; i <= 2; i++) {
                if (example == 1 && i == 1) continue;
                int now = at - 10 + i * 5;
                double x =
                        switch (example) {
                            case 2 -> 0;
                            case 3 -> i * 8;
                            default -> i * 1.39;
                        };
                response.sample(ONE, now, example != 4 || i != 0, x, 81, 0, example != 5 || i != 1);
                response.sample(TWO, now, true, 0, 81, 0, true);
            }
            expect(!response.succeeds(TWO, true, false, 0, 0, 4, 0), "sprint against wall");
            expect(
                    response.succeeds(ONE, example != 6, false, 0, 0, 4, 0) == (example == 0),
                    "sprint example " + example);
        }
        response.begin(SKATE, SKATE.opener, at);
        expect(
                response.type() == RaidResponse.Challenge.SURF
                        && response.succeeds(ONE, false, false, 0, 0, 4, .33)
                        && !response.succeeds(ONE, true, true, 0, 0, 4, .33)
                        && !response.succeeds(ONE, false, false, 0, 0, 4, .15),
                "crest");
        for (int i = 0; i < 16; i++) {
            double x = Math.cos(Math.PI * i / 8), z = Math.sin(Math.PI * i / 8);
            var aim = QUARTZ.opener.aim(0, 81, 0, x * 4, z * 4);
            double gapX = aim.x() + x * 4, gapZ = aim.z() + z * 4;
            expect(
                    aim.hits(x * 4, 81, z * 4) && !aim.betweenHorns(x * 4, 81, z * 4),
                    "marked lane");
            expect(!aim.hits(gapX, 81, gapZ) && aim.betweenHorns(gapX, 81, gapZ), "safe gap");
            expect(
                    !aim.betweenHorns(gapX, 84, gapZ)
                            && !aim.betweenHorns(gapX + 8 * x, 81, gapZ + 8 * z)
                            && !aim.betweenHorns(gapX - 4.5 * z, 81, gapZ + 4.5 * x),
                    "outside does not jam");
        }
    }

    private static void steps() {
        extraCounters();
        var response = new RaidResponse();
        for (var foe : java.util.List.of(POLLEN, CAP, DANCER)) {
            response.begin(foe, foe.opener, 85);
            for (int i = 65; i <= 85; i += 5) {
                response.sample(ONE, i, true, 1, 81, 4);
                response.sample(TWO, i, true, 1, 81, i == 75 ? 4.3 : 4);
            }
            expect(response.succeeds(ONE, true, false, 0, 1, 4, 0), foe);
            expect(!response.succeeds(TWO, true, false, 0, 1, 4, 0), "out and back " + foe);
            response.begin(foe, foe.opener, 140);
            expect(!response.succeeds(ONE, true, true, 0, 1, 4, 0), "stale feet");
        }
        for (var foe : java.util.List.of(ANGLER, MASKER, GLASS, SIREN, NARROW, SPARKBOX, MEDUSA)) {
            response.begin(foe, foe.opener, 50);
            for (int yaw = 0; yaw < 360; yaw++) {
                double angle = Math.toRadians(yaw);
                double dx = -Math.sin(angle) * 2.1, dz = Math.cos(angle) * 2.1;
                expect(response.succeeds(ONE, true, false, yaw, dx, dz, 0), foe);
                expect(!response.succeeds(ONE, true, true, yaw + 180, dx, dz, 0), foe);
            }
        }
        for (var spell : java.util.List.of(TAIKO.opener, TAIKO.finisher)) {
            response.begin(TAIKO, spell, 55);
            expect(
                    response.succeeds(ONE, true, true, 0, 1, 2, 0) == (spell == TAIKO.finisher),
                    spell);
            expect(
                    response.succeeds(ONE, false, false, 0, 1, 2, .65) == (spell == TAIKO.opener),
                    spell);
            expect(!response.succeeds(ONE, false, true, 0, 1, 2, .1), spell);
        }
        expect(
                !RaidTactics.ride(GANTRY.opener, true, true)
                        && !RaidTactics.ride(BELLOWS.opener, true, true)
                        && RaidTactics.ride(DYNAMO.opener, true, true),
                "identical pull input");
        expect(
                RaidTactics.shield(ICECLAW, true, 15, false)
                        && !RaidTactics.shield(ICECLAW, true, 10, false)
                        && !RaidTactics.shield(PHARAOH, true, 15, false)
                        && RaidTactics.shield(PHARAOH, false, 0, false),
                "arrow shutters");
        expect(!RaidTactics.shield(ICECLAW, false, 0, true), "no shield while broken");
        expect(
                !RaidPursuit.contact(1, 0, 0, 1, 2.5)
                        && RaidPursuit.contact(.6, 1, 0, 1, 2.5)
                        && !RaidPursuit.contact(0, 2.51, 0, 1, 2.5),
                "contact reach or side");
        expect(
                !new RaidTactics().combo(CRUCIBLE, CRUCIBLE.opener, true, 2)
                        && new RaidTactics().combo(CRUCIBLE, CRUCIBLE.opener, true, 1),
                "pump intervention");
    }

    private static boolean safe(
            RaidStrike.Aim aim,
            double dx,
            double dz,
            double distance,
            double ahead,
            double lateral,
            double radius) {
        double x = dx * (distance + ahead) + dz * lateral,
                z = dz * (distance + ahead) - dx * lateral;
        if (x * x + z * z < radius * radius || x * x + z * z > 14 * 14 || aim.hits(x, 81, z))
            return false;
        // Exclude paths through the body. Endpoints are player feet, as in the game.
        double length = ahead * ahead + lateral * lateral;
        if (length < .0001) return true;
        double t = Math.clamp(-distance * ahead / length, 0, 1);
        double along = distance + ahead * t;
        return along * along + t * t * lateral * lateral >= radius * radius;
    }

    private static double findExit(
            RaidStrike.Aim aim, double dx, double dz, double distance, double radius) {
        for (int n = 0; n <= 24; n++)
            for (int angle = 0; angle < 36; angle++) {
                double a = Math.PI * angle / 18;
                if (safe(
                        aim,
                        dx,
                        dz,
                        distance,
                        n * .25 * Math.cos(a),
                        n * .25 * Math.sin(a),
                        radius)) return .25 * n;
            }
        throw new AssertionError(aim.spell() + " no way out at " + distance);
    }

    static void verify() {
        steps();
        var challenges = EnumSet.noneOf(RaidResponse.Challenge.class);
        var speeds = EnumSet.noneOf(RaidPursuit.Pace.class);
        int total = 0;
        int[] avoided = new int[7];
        var limits = new double[RaidStrike.Shape.values().length];
        var records = new HashSet<String>();
        // Ignore artwork, names, timing, damage and speed. Preserve actual combat distinctions.
        var elites = new HashSet<String>();
        var bosses = new HashSet<String>();
        for (var theme : cn.contribution.raid.world.RaidLayout.Theme.values()) {
            records.clear();
            for (var foe : RaidCast.roster(theme)) {
                var opening = foe.opener.shape + "/" + foe.opener.effect;
                if (foe.boss()) {
                    expect(
                            bosses.add(
                                    opening + "+" + foe.finisher.shape + "/" + foe.finisher.effect),
                            "repeat boss pattern " + foe);
                } else {
                    expect(elites.add(opening), "repeat elite pattern " + foe);
                }
                var pace = RaidPursuit.pace(foe);
                speeds.add(pace);
                var kit =
                        pace
                                + " "
                                + foe.opener.shape
                                + " "
                                + RaidResponse.challenge(foe, foe.opener)
                                + " "
                                + RaidTactics.dashes(foe, foe.opener)
                                + " "
                                + foe.shield()
                                + " "
                                + foe.hunts();
                expect(records.add(kit), theme + " mechanically overlapping opening " + foe);
                for (int cycle = 0; cycle < (foe.boss() ? 2 : 1); cycle++) {
                    var spell = foe.skill(cycle);
                    var response = new RaidResponse();
                    response.begin(foe, spell, 60);
                    challenges.add(response.type());
                    for (int i = 40; i <= 60; i += 5) response.sample(ONE, i, true, 3, 81, 0);
                    for (int degrees = 0; degrees < 360; degrees += 5)
                        for (double gap : new double[] {1.65, 3., spell.shape.reach - .25}) {
                            double a = Math.toRadians(degrees), dx = -Math.sin(a), dz = Math.cos(a);
                            double radius = foe.boss() ? 1.21 : .92;
                            var aim = spell.aim(0, 81, 0, gap * dx, gap * dz);
                            total++;
                            if (!aim.hits(gap * dx, 81, gap * dz)) {
                                for (int j = 0; j < avoided.length; j++) avoided[j]++;
                                continue;
                            }
                            if (safe(aim, dx, dz, gap, 0, 3.5, radius)) avoided[0]++;
                            if (safe(aim, dx, dz, gap, 3.5, 0, radius)) avoided[1]++;
                            if (safe(
                                    aim,
                                    dx,
                                    dz,
                                    gap,
                                    -Math.min(gap - radius - .01, 3.5),
                                    0,
                                    radius)) avoided[2]++;
                            if (response.succeeds(ONE, true, true, degrees + 180, dx, dz, 0))
                                avoided[3]++;
                            if (response.succeeds(ONE, false, false, degrees + 180, dx, dz, .9))
                                avoided[4]++;
                            if (response.succeeds(ONE, true, false, degrees, dx, dz, 0))
                                avoided[5]++;
                            if (response.succeeds(ONE, true, false, degrees + 180, dx, dz, 0))
                                avoided[6]++;
                            double required = findExit(aim, dx, dz, gap, radius);
                            int slot = aim.spell().shape.ordinal();
                            limits[slot] = Math.max(limits[slot], required);
                            int warning =
                                    cycle == 1 && foe.followTicks(true) > 0
                                            ? foe.followTicks(true)
                                            : foe.windup();
                            expect(
                                    required <= (warning - 12) * .21,
                                    spell + " tight travel " + required);
                        }
                }
            }
        }
        expect(
                challenges.size() == RaidResponse.Challenge.values().length
                        && speeds.size() == RaidPursuit.Pace.values().length,
                "missing style");
        expect(
                total == 112 * 72 * 3 && Arrays.stream(avoided).max().orElseThrow() < total * .90,
                "dominant blind response");
        System.out.println(
                "RAID_VARIETY_PASS "
                        + total
                        + " samples; sidestep, retreat, close, crouch, hop, turn, stand="
                        + Arrays.toString(avoided)
                        + " max travel="
                        + Arrays.toString(limits));
    }

    public static void main(String[] args) {
        verify();
    }
}
