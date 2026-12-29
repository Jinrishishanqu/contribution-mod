package cn.contribution.raid;

/**
 * Pure decisions shared by the combat loop and the encounter replays. All times are server ticks.
 */
final class RaidTactics {
    private int heat;
    private int blindSince = -1;

    static RaidStrike next(RaidThreat enemy, int cycle, int pumps, boolean pursuing) {
        return switch (enemy) {
            case SMITH -> pumps == 2 ? enemy.skill(cycle) : RaidStrike.FURNACE;
            case REGENT,
                    ARCHIVIST,
                    DYNAMO,
                    BELLOWS,
                    SNAP,
                    SOLSTICE,
                    ANGLER,
                    TURTLE,
                    VIXEN,
                    PALIMPSEST,
                    ASTROLABE ->
                    enemy.opener;
            case WATCHMAN -> pursuing ? RaidStrike.PETALS : RaidStrike.LANTERNS;
            default -> enemy.skill(cycle);
        };
    }

    static RaidStrike atRange(RaidStrike preferred, double distanceSquared) {
        if (preferred == RaidStrike.UNLOAD && distanceSquared > 16) return RaidStrike.TRACK;
        if (preferred == RaidStrike.ECLIPSE && distanceSquared < 4) return RaidStrike.SPEAR;
        if (preferred == RaidStrike.ICE && distanceSquared > 16) return RaidStrike.SLEET;
        return preferred;
    }

    enum AimRule {
        TARGET,
        MEMORY,
        TURN,
        LOCKED,
        SELF
    }

    static AimRule aimRule(RaidThreat foe) {
        return switch (foe) {
            case VIXEN, GANTRY, ARCHIVIST, AURORA -> AimRule.MEMORY;
            case ASTROLABE -> AimRule.TURN;
            case BELLOWS -> AimRule.LOCKED;
            case REGENT, DYNAMO, STINGER, SOLSTICE -> AimRule.SELF;
            default -> AimRule.TARGET;
        };
    }

    static boolean dashes(RaidThreat enemy, RaidStrike spell) {
        if (spell != enemy.opener) return spell == RaidStrike.TRACK;
        return switch (enemy.habit) {
            case PISTON, RUSH, WHEEL, SKATE, DIVE -> true;
            default -> false;
        };
    }

    static int dashLength(RaidThreat enemy, boolean angry) {
        return switch (enemy.habit) {
            case CRASH, WHEEL -> angry ? 14 : 10;
            case SKATE -> angry ? 16 : 13;
            case DIVE -> 7;
            default -> 8;
        };
    }

    static boolean shield(RaidThreat enemy, boolean charging, int remaining, boolean recovering) {
        if (!enemy.shield() || recovering) return false;
        // The ice crab's two plates only open at the last beat. Others expose themselves
        // throughout the cast. Projectile travel time matters for the last shot.
        return !charging || enemy == RaidThreat.ICECLAW && remaining > 10;
    }

    static boolean closeBehind(RaidStrike.Aim aim, double cx, double cz, double x, double z) {
        double dx = x - cx, dz = z - cz;
        return dx * dx + dz * dz <= 16 && dx * aim.forwardX() + dz * aim.forwardZ() < -.25;
    }

    int heat() {
        return heat;
    }

    boolean combo(RaidThreat enemy, RaidStrike cast, boolean angry, int pumps) {
        if (cast != enemy.opener) return false;
        return switch (enemy) {
            case REGENT,
                    ARCHIVIST,
                    DYNAMO,
                    BELLOWS,
                    SNAP,
                    ANGLER,
                    TURTLE,
                    VIXEN,
                    PALIMPSEST,
                    ASTROLABE ->
                    true;
            case GANTRY, ICECLAW, AURORA, POLLEN, STINGER, TAIKO -> angry;
            case CRUCIBLE -> angry && pumps < 2;
            case SMITH -> {
                if (pumps == 2) {
                    heat = 0;
                    yield false;
                }
                heat += angry ? 2 : 1;
                if (heat < 2 + pumps) yield false;
                heat = 0;
                yield true;
            }
            default -> false;
        };
    }

    void interrupted() {
        heat = 0;
        blindSince = -1;
    }

    /** Briefly crossing a thin pillar must not count as breaking pursuit. */
    boolean lost(int now, boolean visible) {
        if (visible) blindSince = -1;
        else if (blindSince < 0) blindSince = now;
        return blindSince >= 0 && now - blindSince >= 10;
    }

    static boolean shielded(float yaw, double vx, double vz, boolean angry) {
        // The projectile's incoming vector is independent of where its owner moved after firing.
        double len = Math.hypot(vx, vz);
        if (len < 1e-6) return false;
        double angle = Math.toRadians(yaw);
        double facing = (Math.sin(angle) * vx - Math.cos(angle) * vz) / len;
        return facing >= (angry ? 0 : .5) - 1e-7;
    }

    static boolean rebound(RaidStrike.Aim attack, int hits, double x, double y, double z) {
        return hits == 0
                && (attack.spell() == RaidStrike.FOLD
                        || attack.spell() == RaidStrike.INK
                        || attack.spell() == RaidStrike.SNAP_RETURN
                        || attack.spell() == RaidStrike.PALIMPSEST_RETURN)
                && attack.hits(x, y, z);
    }

    static boolean ride(RaidStrike spell, boolean sneaking, boolean grounded) {
        // Pull is a damage effect. Only these currents can be ridden by crouching.
        if (!sneaking || !grounded) return false;
        return switch (spell) {
            case UNDERTOW, RIPPLE, DYNAMO_OPEN, ANGLER_RETURN, URNS_OPEN, GLOBE_OPEN -> true;
            default -> false;
        };
    }
}
