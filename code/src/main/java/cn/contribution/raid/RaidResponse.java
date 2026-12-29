package cn.contribution.raid;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Voluntary vanilla inputs. A point outside the locked area is always safe. Each candidate standing
 * inside it gets a separate decision, even in a contested group.
 */
final class RaidResponse {
    enum Challenge {
        FOOTWORK("", 0, ""),
        RUN("末段连续疾跑，或躲开火环", 20, "现在疾跑"),
        SURF("起跳借浪缓降，或离开亮线", 10, "现在起跳"),
        HOP("波到时腾空，或离开亮区", 10, "现在起跳"),
        BRACE("落下时蹲稳，或离开亮区", 15, "落地潜行"),
        TURN("命中前转身背对它", 20, "现在背对它"),
        STILL("末段静止一秒，或离开亮区", 30, "站稳别动"),
        CURRENT("蹲稳借力，或离开亮区", 15, "蹲稳借力");

        final String cue;
        final int lead;
        final String action;

        Challenge(String cue, int lead, String action) {
            this.cue = cue;
            this.lead = lead;
            this.action = action;
        }
    }

    private record Foot(double x, double y, double z, int since) {
        boolean holds(double px, double py, double pz) {
            double dx = px - x, dz = pz - z;
            return dx * dx + dz * dz <= .0144 && Math.abs(y - py) < .09;
        }
    }

    private final Map<UUID, Foot> feet = new HashMap<>();
    private Challenge challenge = Challenge.FOOTWORK;
    private int fire;

    static Challenge challenge(RaidThreat enemy, RaidStrike spell) {
        return switch (enemy.habit) {
            case DRUM -> spell == enemy.opener ? Challenge.HOP : Challenge.BRACE;
            case WICK -> Challenge.RUN;
            case SURF -> Challenge.SURF;
            case QUAKE -> Challenge.HOP;
            case WHEEL -> spell == enemy.finisher ? Challenge.HOP : Challenge.FOOTWORK;
            case GAZE -> Challenge.TURN;
            case LURE -> spell == enemy.opener ? Challenge.TURN : Challenge.CURRENT;
            case STILL, SPORE -> spell == enemy.opener ? Challenge.STILL : Challenge.FOOTWORK;
            case BUOY ->
                    spell.effect == RaidStrike.Effect.PULL ? Challenge.CURRENT : Challenge.BRACE;
            default -> RaidTactics.ride(spell, true, true) ? Challenge.CURRENT : Challenge.FOOTWORK;
        };
    }

    void begin(RaidThreat enemy, RaidStrike spell, int fireAt) {
        feet.clear();
        challenge = challenge(enemy, spell);
        fire = fireAt;
    }

    Challenge type() {
        return challenge;
    }

    boolean sampling(int now) {
        int left = fire - now;
        return left >= 0
                && switch (challenge) {
                    case STILL -> left <= 20;
                    case RUN -> left <= 10;
                    default -> false;
                };
    }

    // Track the whole stationary interval. Counting only the endpoint permits sprinting out and
    // back.
    void sample(UUID player, int now, boolean grounded, double x, double y, double z) {
        sample(player, now, grounded, x, y, z, false);
    }

    void sample(
            UUID player,
            int now,
            boolean grounded,
            double x,
            double y,
            double z,
            boolean sprinting) {
        if (!sampling(now)) return;
        if (!grounded || challenge == Challenge.RUN && !sprinting) {
            feet.remove(player);
            return;
        }
        var last = feet.get(player);
        // Require three consecutive server samples. A raised sprint flag alone (running
        // into a wall), a blink, or a late tap on the final tick cannot extinguish the wick.
        if (challenge == Challenge.RUN) {
            if (now == fire - 10) {
                feet.put(player, new Foot(x, y, z, now));
            } else if (last != null && now == last.since + 5) {
                double dx = x - last.x, dz = z - last.z;
                double d2 = dx * dx + dz * dz;
                if (d2 >= .75 * .75 && d2 <= 2.25 * 2.25) feet.put(player, new Foot(x, y, z, now));
                else feet.remove(player);
            } else feet.remove(player);
            return;
        }
        if (last == null || !last.holds(x, y, z)) feet.put(player, new Foot(x, y, z, now));
    }

    /**
     * dx,dz point from the creature to the player. Yaw alone prevents a free dodge by looking up.
     */
    boolean succeeds(
            UUID player,
            boolean grounded,
            boolean sneak,
            float yaw,
            double dx,
            double dz,
            double height) {
        return switch (challenge) {
            case FOOTWORK -> false;
            case RUN -> {
                var foot = feet.get(player);
                yield grounded && foot != null && foot.since == fire;
            }
            case SURF, HOP -> !grounded && height >= .32;
            case BRACE, CURRENT -> grounded && sneak;
            case TURN -> {
                double angle = Math.toRadians(yaw);
                double distance = Math.hypot(dx, dz);
                yield distance > .01
                        && dz * Math.cos(angle) - dx * Math.sin(angle) >= .40 * distance;
            }
            case STILL -> {
                var foot = feet.get(player);
                yield grounded && foot != null && fire - foot.since >= 20;
            }
        };
    }
}
