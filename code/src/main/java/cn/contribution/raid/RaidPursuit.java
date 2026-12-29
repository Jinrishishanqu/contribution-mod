package cn.contribution.raid;

import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.Vec3;

import java.util.UUID;

/**
 * Navigation between spells. A single, dodgeable contact can be pending, never a vanilla AI hit.
 */
final class RaidPursuit {
    enum Pace {
        CHASE("直接追击", 0, 1.10),
        SIDESTEP("横移换位", 4, 1.15),
        KEEP("拉开距离", 7, 1.07),
        CIRCLE("绕圈施压", 5, 1.02),
        STALK("缓步逼近", 2, .89),
        SENTRY("据点守卫", 5, .80),
        VAULT("快速接近", 3, 1.24),
        SHUFFLE("重甲推进", 1, .79);

        final String label;
        final int gap;
        final double speed;

        Pace(String label, int gap, double speed) {
            this.label = label;
            this.gap = gap;
            this.speed = speed;
        }
    }

    static Pace pace(RaidThreat foe) {
        return switch (foe.habit) {
            case DIVE, BURROW, HUNT, SCOUT -> Pace.VAULT;
            case KITE, FLARE, STILL, SPORE, LURE, GAZE -> Pace.KEEP;
            case SCISSOR, HINGE, SKATE, MIRAGE -> Pace.SIDESTEP;
            case SURF, WICK, TIDE, BUOY, REFLECT, POLAR, ECLIPTIC -> Pace.CIRCLE;
            case LID, SPOOL, WINCH, QUAKE, HEAT, CINDERS, ROOT, POOL -> Pace.SENTRY;
            case BREAKER, PLATE, SHIELD, SENTINEL -> Pace.SHUFFLE;
            case TUSK, KILN, SAND, JAWS, DRUM, SPROUT, NURSE, TRACE -> Pace.STALK;
            default -> Pace.CHASE;
        };
    }

    private final RaidSession game;
    private final RaidThreat foe;
    private final Mob mob;
    private final RaidRegalia rig;
    private final Pace pace;
    private int moveAt, biteAt, nextContact;
    private UUID quarry;
    private double fx, fz;

    RaidPursuit(RaidSession game, RaidThreat foe, Mob mob, RaidRegalia rig) {
        this.game = game;
        this.foe = foe;
        this.mob = mob;
        this.rig = rig;
        pace = pace(foe);
    }

    int biteAt() {
        return biteAt;
    }

    void clear() {
        biteAt = 0;
        quarry = null;
        mob.getNavigation().stop();
        mob.setTarget(null);
    }

    private boolean inside() {
        return !mob.hasHome() || mob.isWithinHome();
    }

    private ServerPlayer acquire() {
        double best = 17 * 17;
        ServerPlayer pick = null;
        for (var runner : game.runners.values()) {
            var p = runner.player;
            double distance = p.distanceToSqr(mob);
            if (distance >= best || game.combat.hidden(p) || !p.isAlive() || !mob.hasLineOfSight(p))
                continue;
            best = distance;
            pick = p;
        }
        return pick;
    }

    // Home or a decoy takes priority. Do not path on every tick, or towards unloaded blocks.
    private boolean redirected(int now) {
        boolean outside = !inside();
        var lure = game.combat.distraction(mob);
        if (!outside && lure == null) return false;
        mob.setTarget(null);
        if (now >= moveAt) {
            moveAt = now + 20;
            var aim = outside ? Vec3.atBottomCenterOf(mob.getHomePosition()) : lure;
            mob.getNavigation().moveTo(aim.x, aim.y, aim.z, 1.16);
        }
        return true;
    }

    void steer(int now, boolean angry, boolean canBite) {
        if (redirected(now) || now < moveAt || mob.isNoAi()) return;
        var target = acquire();
        mob.setTarget(target);
        moveAt = now + (target == null ? 20 : 15);
        if (target == null) {
            if (mob.hasHome()
                    && mob.distanceToSqr(Vec3.atBottomCenterOf(mob.getHomePosition())) > 16) {
                var home = mob.getHomePosition();
                mob.getNavigation().moveTo(home.getX() + .5, home.getY(), home.getZ() + .5, .96);
            } else mob.getNavigation().stop();
            return;
        }
        double x = target.getX() - mob.getX(), z = target.getZ() - mob.getZ();
        double length = Math.max(.01, Math.hypot(x, z));
        double dx = x / length, dz = z / length;
        mob.getLookControl().setLookAt(target, 40, 35);
        if (canBite
                && now >= nextContact
                && length <= reach()
                && Math.abs(mob.getY() - target.getY()) < 1.8) {
            quarry = target.getUUID();
            biteAt = now + 15;
            nextContact = now + (angry ? 40 : 55);
            fx = dx;
            fz = dz;
            mob.getNavigation().stop();
            mob.setNoAi(true);
            float yaw = RaidStrike.yaw(x, z);
            mob.setYRot(yaw);
            mob.setYBodyRot(yaw);
            mob.setYHeadRot(yaw);
            mob.setCustomName(
                    Component.literal(foe.title + " · " + warning())
                            .withStyle(ChatFormatting.GOLD));
            game.engine.level.playSound(
                    null,
                    mob.blockPosition(),
                    SoundEvents.RAVAGER_STEP,
                    SoundSource.HOSTILE,
                    .56f,
                    1.5f);
            arc();
            return;
        }
        double speed = pace.speed + (angry ? .14 : 0);
        double gap = Math.min(foe.opener.shape.reach - 2.5, pace.gap);
        // A circle or strafe uses a different tangential step, not a teleport. Navigation
        // resolves stairs, short ledges and the width of this particular vanilla body.
        int side = (now / 60 + foe.ordinal()) % 2 == 0 ? 1 : -1;
        if (length > gap + 2 || pace == Pace.CHASE || pace == Pace.VAULT || pace == Pace.STALK) {
            if (length <= 1.6) {
                mob.getNavigation().stop();
                return;
            }
            mob.getNavigation().moveTo(target, speed);
        } else if (pace == Pace.KEEP || pace == Pace.SIDESTEP || pace == Pace.CIRCLE) {
            double across = side * (pace == Pace.SIDESTEP ? 3.6 : pace == Pace.CIRCLE ? 2.7 : 1.65);
            double radial = Math.clamp(length - gap, -3, 2);
            var point = mob.position().add(dx * radial - dz * across, 0, dz * radial + dx * across);
            if (!mob.hasHome() || mob.isWithinHome(point)) {
                mob.getNavigation().moveTo(point.x, point.y, point.z, speed);
            } else mob.getNavigation().moveTo(target, speed);
        } else {
            mob.getNavigation().stop();
            float yaw = RaidStrike.yaw(x, z);
            mob.setYRot(yaw);
            mob.setYBodyRot(yaw);
        }
    }

    String warning() {
        return switch (foe.body) {
            case PRESS, ENGINE, FORK, CART, KETTLE, BEETLE -> "撞击";
            case CRAB, MANTIS, SPIDER, SCORPION -> "夹击";
            case ORB, ORRERY, BOOK, ROCKET, GYRO, BELL -> "震荡";
            default -> "扑咬";
        };
    }

    private double reach() {
        return foe.boss() ? 3.05 : 2.4;
    }

    private void arc() {
        for (int i = -3; i <= 3; i++) {
            double a = i * .29;
            var x = (fx * Math.cos(a) - fz * Math.sin(a)) * reach();
            var z = (fz * Math.cos(a) + fx * Math.sin(a)) * reach();
            game.engine.level.sendParticles(
                    ParticleTypes.CRIT,
                    mob.getX() + x,
                    mob.getY() + .45,
                    mob.getZ() + z,
                    1,
                    .01,
                    .02,
                    .01,
                    0);
        }
    }

    static boolean contact(double dx, double dz, double fx, double fz, double radius) {
        double r2 = dx * dx + dz * dz, projection = dx * fx + dz * fz;
        return r2 <= radius * radius && projection > 0 && projection * projection >= .41 * r2;
    }

    /**
     * Finish/cancel one telegraphed bite. A target who sidesteps, hides or leaves cannot be hit.
     */
    boolean resolve(int now, boolean cancel) {
        if (biteAt == 0) return false;
        if (!cancel && now < biteAt) {
            if (now == biteAt - 5) arc();
            return false;
        }
        var member = game.runners.get(quarry);
        clear();
        mob.setNoAi(false);
        if (cancel || member == null) return true;
        rig.launch(RaidMotion.Action.CONTACT);
        var p = member.player;
        if (!p.isAlive()
                || !inside()
                || game.combat.hidden(p)
                || !mob.hasLineOfSight(p)
                || Math.abs(p.getY() - mob.getY()) > 1.8
                || !contact(p.getX() - mob.getX(), p.getZ() - mob.getZ(), fx, fz, reach())
                || RaidOutfit.blocks(game, member, mob)) return true;
        // A paper ward is reserved for a charged skill, not a regular melee swipe.
        p.hurtServer(game.engine.level, mob.damageSources().mobAttack(mob), foe.boss() ? 3 : 2);
        return true;
    }
}
