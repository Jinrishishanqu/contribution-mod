package cn.contribution.raid;

import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Mob;

import java.util.List;

/**
 * The supervisor telegraphs a short, stationary pulse. Nothing scans outside the current roster.
 */
final class RaidOverseer {
    static final String NAME = "总控 · 监工";
    static final int RANGE = 4;
    private final RaidSession session;
    private final Mob mob;
    private int fireAt, next;
    private final String attack;

    RaidOverseer(RaidSession session, Mob mob) {
        this.session = session;
        this.mob = mob;
        attack =
                switch (session.ground.layout().theme()) {
                    case DEPOT -> "卸货冲击";
                    case FROST -> "急冻";
                    case FORGE -> "热浪";
                };
        mob.setCustomNameVisible(true);
    }

    void tick() {
        int now = session.elapsed;
        if (now < next || now % 5 != 0 || !mob.isAlive()) return;
        if (session.combat.muted(mob.getUUID()) || session.combat.distraction(mob) != null) {
            if (fireAt != 0) reset(now);
            return;
        }
        if (fireAt != 0) {
            if (now >= fireAt) {
                reset(now);
                impact();
            } else if ((fireAt - now) % 10 == 0) ring();
            return;
        }
        for (var member : session.runners.values()) {
            var player = member.player;
            if (!session.combat.hidden(player)
                    && mob.distanceToSqr(player) <= 25
                    && mob.hasLineOfSight(player)) {
                charge(now);
                break;
            }
        }
    }

    private void charge(int now) {
        mob.getNavigation().stop();
        mob.setNoAi(true);
        fireAt = now + 50;
        mob.setCustomName(Component.literal(attack + " · 蓄力").withStyle(ChatFormatting.YELLOW));
        session.engine.level.playSound(
                null,
                mob.blockPosition(),
                SoundEvents.BEACON_ACTIVATE,
                SoundSource.HOSTILE,
                .85f,
                1.5f);
        for (var m : session.runners.values())
            if (mob.distanceToSqr(m.player) <= 64 && mob.hasLineOfSight(m.player))
                session.message(m, attack + "蓄力 · 退到光环外或躲到墙后");
        ring();
    }

    private void reset(int now) {
        fireAt = 0;
        next = now + 160;
        mob.setNoAi(false);
        mob.setCustomName(Component.literal(NAME).withStyle(ChatFormatting.RED));
    }

    private void ring() {
        var particle =
                switch (session.ground.layout().theme()) {
                    case FROST -> ParticleTypes.SNOWFLAKE;
                    case DEPOT -> ParticleTypes.ELECTRIC_SPARK;
                    case FORGE -> ParticleTypes.SMALL_FLAME;
                };
        for (int k = 0; k < 16; k++) {
            double a = k * Math.PI / 8;
            session.engine.level.sendParticles(
                    particle,
                    mob.getX() + RANGE * Math.cos(a),
                    mob.getY() + .25,
                    mob.getZ() + RANGE * Math.sin(a),
                    2,
                    .05,
                    .15,
                    .05,
                    .02);
        }
    }

    private void impact() {
        var level = session.engine.level;
        level.playSound(
                null,
                mob.blockPosition(),
                SoundEvents.IRON_GOLEM_ATTACK,
                SoundSource.HOSTILE,
                1,
                .75f);
        // Damage may remove players synchronously, including the last runner.
        for (var m : List.copyOf(session.runners.values())) {
            var p = m.player;
            if (mob.distanceToSqr(p) > RANGE * RANGE
                    || !mob.hasLineOfSight(p)
                    || session.combat.hidden(p)) continue;
            if (!p.hurtServer(level, mob.damageSources().mobAttack(mob), 5)
                    || session.engine.active(p) != session) continue;
            switch (session.ground.layout().theme()) {
                case DEPOT -> RaidCombat.move(p, mob, 1.15);
                case FROST -> RaidCombat.effect(p, MobEffects.SLOWNESS, 55, 2);
                case FORGE -> p.igniteForSeconds(3);
            }
        }
    }
}
