package cn.contribution.raid;

import cn.contribution.raid.RaidRegalia.Pose;

import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.BossEvent;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/** Explicit wind-up, locked footprint, interrupted recovery and a one-way second phase. */
final class RaidOverseer implements AutoCloseable {
    final Mob mob;
    final RaidThreat enemy;
    private final RaidSession session;
    private final ServerBossEvent health;
    private final RaidRegalia ornaments;
    private final int threshold;
    private int fireAt, next, cycle, recoverUntil, iceUntil, dashLeft;
    private double markX, markZ;
    private float pressure;
    private RaidStrike.Aim cast, ice;
    private Vec3 dash;
    private Display.ItemDisplay warning, frostMark;
    private boolean closed, angry, follow;
    private int cancelHint;

    RaidOverseer(RaidSession session, Mob mob, RaidThreat enemy) {
        this.session = session;
        this.mob = mob;
        this.enemy = enemy;
        threshold = enemy.stagger(session.runners.size());
        ornaments = enemy.boss() ? new RaidRegalia(session, mob, enemy) : null;
        health =
                enemy.boss()
                        ? new ServerBossEvent(
                                mob.getUUID(),
                                Component.literal(enemy.title),
                                BossEvent.BossBarColor.RED,
                                BossEvent.BossBarOverlay.PROGRESS)
                        : null;
    }

    void tick() {
        int now = session.elapsed;
        if (closed) return;
        if (!mob.isAlive()) {
            close();
            return;
        }
        if (dashLeft > 0) travel(now);
        if (now % 5 != 0) return;
        if (health != null) updateBar();
        if (ice != null) frost(now);
        if (!angry
                && (enemy.boss()
                        ? mob.getHealth() * 2 <= mob.getMaxHealth()
                        : session.mission.elitesDown() > 0)) {
            angry = true;
            cycle = enemy.boss() && enemy.firstEnraged() == enemy.finisher ? 1 : 0;
            next = Math.min(next, now + 25);
            if (health != null) health.setColor(BossEvent.BossBarColor.PURPLE);
            if (cast == null && recoverUntil == 0) name();
            announce(enemy.mechanic());
        }
        if (recoverUntil > 0) {
            if (now < recoverUntil) return;
            mob.setNoAi(false);
            recoverUntil = 0;
            name();
        }
        if (dashLeft > 0) return;
        if (session.combat.muted(mob.getUUID()) || session.combat.distraction(mob) != null) {
            if (cast != null) interrupt();
            return;
        }
        if (cast != null) {
            if (now >= fireAt) release(now);
            else if ((fireAt - now) % 10 == 0) outline(cast);
            return;
        }
        if (now < next || (mob.hasHome() && !mob.isWithinHome())) return;
        RaidStrike spell = enemy.skill(cycle);
        ServerPlayer target = choose(spell);
        if (target == null
                && enemy.boss()
                && spell != enemy.finisher
                && enemy.finisher.shape.reach > spell.shape.reach) {
            spell = enemy.finisher;
            target = choose(spell);
        }
        if (target != null) {
            cycle = spell == enemy.opener ? 1 : 0;
            charge(spell, target.getX(), target.getZ(), false, now);
        }
    }

    private void updateBar() {
        var pose =
                cast != null
                        ? Pose.READY
                        : recoverUntil != 0 ? Pose.EXPOSED : angry ? Pose.SURGE : Pose.IDLE;
        boolean nearby = false;
        for (var m : session.runners.values()) {
            double d = m.player.distanceToSqr(mob);
            if (d <= 40 * 40) nearby = true;
            if (d <= 24 * 24) {
                if (!health.getPlayers().contains(m.player)) health.addPlayer(m.player);
            } else removeViewer(m.player);
        }
        if (nearby) health.setProgress(mob.getHealth() / mob.getMaxHealth());
        ornaments.update(nearby, pose);
    }

    private ServerPlayer choose(RaidStrike spell) {
        ServerPlayer best = null;
        double score = -Double.MAX_VALUE, range = spell.shape.reach * spell.shape.reach;
        for (var member : session.runners.values()) {
            var p = member.player;
            double d = mob.distanceToSqr(p);
            if (d > range
                    || Math.abs(p.getY() - mob.getY()) > 2.5
                    || session.combat.hidden(p)
                    || !mob.hasLineOfSight(p)) continue;
            // Prefer a distant deck for falling ice, or a target branded by the lanterns.
            double priority = spell == RaidStrike.SLEET ? d : -d;
            if (enemy == RaidThreat.WATCHMAN && p.hasEffect(MobEffects.GLOWING)) priority += 100;
            if (priority > score) {
                score = priority;
                best = p;
            }
        }
        return best;
    }

    private void announce(String text) {
        for (var runner : session.runners.values())
            if (runner.player.distanceToSqr(mob) < 24 * 24) RaidEngine.tell(runner.player, text);
    }

    private void name() {
        var label =
                enemy.title
                        + (angry
                                ? (enemy == RaidThreat.PHARAOH
                                        ? " · 合面挡箭"
                                        : enemy.boss() ? " · 二阶段" : " · 独守")
                                : "");
        mob.setCustomName(
                Component.literal(label)
                        .withStyle(enemy.boss() ? ChatFormatting.RED : ChatFormatting.GOLD));
        if (health != null) health.setName(Component.literal(label));
    }

    private void charge(RaidStrike spell, double x, double z, boolean second, int now) {
        follow = second;
        markX = x;
        markZ = z;
        pressure = 0;
        mob.getNavigation().stop();
        mob.stopUsingItem();
        mob.setNoAi(true);
        float yaw = RaidStrike.yaw(x - mob.getX(), z - mob.getZ());
        mob.setYRot(yaw);
        mob.setYHeadRot(yaw);
        mob.setYBodyRot(yaw);
        cast = spell.aim(mob.getX(), mob.getY(), mob.getZ(), x, z);
        warning = RaidWarning.draw(session.engine.level, cast, false);
        fireAt = now + (second ? 35 : enemy.windup());
        mob.setCustomName(
                Component.literal(spell.title + " · 蓄力").withStyle(ChatFormatting.YELLOW));
        status();
        session.engine.level.playSound(
                null,
                mob.blockPosition(),
                SoundEvents.BEACON_ACTIVATE,
                SoundSource.HOSTILE,
                .8f,
                second ? 1.8f : enemy.boss() ? 1.35f : 1.65f);
        for (var member : session.runners.values()) {
            if (member.player.distanceToSqr(mob) <= 15 * 15 && mob.hasLineOfSight(member.player))
                session.message(member, spell.cue());
        }
        outline(cast);
    }

    private void status() {
        if (health != null)
            health.setName(
                    Component.literal(
                            (follow ? "追击 · " : angry ? "二阶段 · " : "")
                                    + cast.spell().title
                                    + " · "
                                    + cast.spell().shape.dodge
                                    + " · 打断 "
                                    + (int) pressure
                                    + "/"
                                    + threshold));
    }

    boolean blocksArrow(ServerPlayer attacker) {
        if (!closed && angry && enemy == RaidThreat.PHARAOH && cast == null && recoverUntil == 0) {
            if (session.elapsed >= cancelHint) {
                RaidEngine.overlay(attacker, "合面挡箭 · 近战或等蓄力时再射");
                cancelHint = session.elapsed + 30;
            }
            return true;
        }
        return false;
    }

    void struck(float damage) {
        if (closed || cast == null || !mob.isAlive() || !(damage > 0)) return;
        pressure += damage;
        if (pressure >= threshold) interrupt();
        else status();
    }

    boolean interrupt() {
        if (closed || cast == null || !mob.isAlive()) return false;
        recover(session.elapsed, 40, "施法打断");
        return true;
    }

    private void recover(int now, int duration, String reason) {
        clearCast();
        dashLeft = 0;
        recoverUntil = now + duration;
        next =
                Math.max(
                        now + enemy.cooldown() - (angry ? (enemy.boss() ? 20 : 40) : 0),
                        recoverUntil + 20);
        mob.setNoAi(true);
        mob.setCustomName(Component.literal(reason + " · 破绽").withStyle(ChatFormatting.AQUA));
        if (health != null)
            health.setName(Component.literal(enemy.title + " · " + reason + " · 现在反击"));
    }

    private void release(int now) {
        var locked = cast;
        clearCast();
        var spell = locked.spell();
        int hits = impact(locked);
        if (closed || session.closed || !mob.isAlive()) return;
        if (angry) {
            if (enemy == RaidThreat.FOREMAN && spell == RaidStrike.TRACK) {
                dash = new Vec3(locked.forwardX() * .60, 0, locked.forwardZ() * .60);
                dashLeft = 12;
                mob.setCustomName(Component.literal("冲车 · 横移避开").withStyle(ChatFormatting.YELLOW));
                if (health != null) health.setName(Component.literal("监工 · 冲车"));
                return;
            }
            if (enemy == RaidThreat.ADMIRAL && spell == RaidStrike.SLEET) {
                ice = locked;
                if (frostMark != null) frostMark.discard();
                frostMark = RaidWarning.draw(session.engine.level, ice, true);
                iceUntil = now + 100;
                outline(ice);
            }
            if (enemy == RaidThreat.WARDEN && spell == RaidStrike.THORN && hits > 0) mob.heal(4);
            if (!follow && enemy.chains(spell)) {
                // The library remembers the old footprint. Smith and regent lock a fresh aim.
                var victim = choose(enemy.finisher);
                if (enemy == RaidThreat.ARCHIVIST || victim != null) {
                    if (enemy != RaidThreat.ARCHIVIST) {
                        markX = victim.getX();
                        markZ = victim.getZ();
                    }
                    cycle = 0;
                    charge(enemy.finisher, markX, markZ, true, now);
                    return;
                }
            }
        }
        recover(now, follow ? 30 : 20, "收招");
        if (angry && enemy == RaidThreat.WATCHMAN && hits > 0 && spell == RaidStrike.LANTERNS) {
            RaidCombat.effect(mob, MobEffects.SPEED, 95, 1);
            next = now + 45;
        }
    }

    private void travel(int now) {
        double x = mob.getX(), z = mob.getZ();
        mob.move(MoverType.SELF, dash);
        if (Math.hypot(mob.getX() - x, mob.getZ() - z) < .32) recover(now, 55, "撞停");
        else if (--dashLeft == 0) recover(now, 25, "制动");
    }

    private void frost(int now) {
        if (now >= iceUntil) {
            ice = null;
            if (frostMark != null) frostMark.discard();
            frostMark = null;
            return;
        }
        if (now % 20 != 0) return;
        outline(ice);
        for (var member : session.runners.values()) {
            var p = member.player;
            if (ice.hits(p.getX(), p.getY(), p.getZ())
                    && mob.hasLineOfSight(p)
                    && !session.combat.hidden(p)) RaidCombat.effect(p, MobEffects.SLOWNESS, 25, 1);
        }
    }

    private void outline(RaidStrike.Aim aim) {
        var particle =
                switch (enemy.theme) {
                    case FROST -> ParticleTypes.SNOWFLAKE;
                    case DEPOT -> ParticleTypes.ELECTRIC_SPARK;
                    case FORGE -> ParticleTypes.SMALL_FLAME;
                    case GROVE -> ParticleTypes.HAPPY_VILLAGER;
                    case DUNE -> ParticleTypes.WAX_ON;
                    case REEF -> ParticleTypes.SOUL_FIRE_FLAME;
                    case BLOOM -> ParticleTypes.CHERRY_LEAVES;
                    case ARCHIVE -> ParticleTypes.WITCH;
                };
        aim.outline(
                (x, y, z) ->
                        session.engine.level.sendParticles(
                                particle, x, y, z, 2, .06, .14, .06, .02));
    }

    private int impact(RaidStrike.Aim locked) {
        var level = session.engine.level;
        level.playSound(
                null,
                mob.blockPosition(),
                SoundEvents.IRON_GOLEM_ATTACK,
                SoundSource.HOSTILE,
                1,
                .75f);
        int hits = 0;
        // Damage may synchronously settle a player and close the entire field.
        for (var m : List.copyOf(session.runners.values())) {
            if (closed || session.closed || !mob.isAlive()) break;
            var p = m.player;
            if (!locked.hits(p.getX(), p.getY(), p.getZ())
                    || !mob.hasLineOfSight(p)
                    || session.combat.hidden(p)) continue;
            if (m.wardUntil > session.elapsed) {
                m.wardUntil = 0;
                session.message(m, "护身纸符抵消了" + locked.spell().title);
                continue;
            }
            if (!p.hurtServer(level, mob.damageSources().mobAttack(mob), locked.spell().damage)
                    || session.engine.active(p) != session) continue;
            hits++;
            switch (locked.spell().effect) {
                case PUSH -> RaidCombat.move(p, mob, 1.15);
                case PULL -> RaidCombat.move(p, mob, -.92);
                case CHILL -> RaidCombat.effect(p, MobEffects.SLOWNESS, 55, 2);
                case BURN -> p.igniteForSeconds(3);
                case ROOT -> RaidCombat.effect(p, MobEffects.SLOWNESS, 30, 5);
                case WEAK -> RaidCombat.effect(p, MobEffects.WEAKNESS, 75, 0);
                case MARK -> RaidCombat.effect(p, MobEffects.GLOWING, 100, 0);
                case SAP -> mob.heal(2);
            }
        }
        return hits;
    }

    void removeViewer(ServerPlayer p) {
        if (health != null && health.getPlayers().contains(p)) health.removePlayer(p);
    }

    private void clearCast() {
        if (warning != null) warning.discard();
        warning = null;
        cast = null;
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        clearCast();
        if (frostMark != null) frostMark.discard();
        frostMark = null;
        if (health != null) health.removeAllPlayers();
        if (ornaments != null) ornaments.close();
    }
}
