package cn.contribution.raid;

import cn.contribution.raid.RaidSession.Runner;

import net.minecraft.core.Holder;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Ability targets come only from the participants and the bounded guard list of this mission. */
final class RaidCombat {
    private final RaidSession session;
    private final Map<UUID, Integer> disarmed = new HashMap<>();
    private Vec3 lure;
    private int lureUntil;
    private boolean resolving;

    RaidCombat(RaidSession session) {
        this.session = session;
    }

    static void effect(LivingEntity target, Holder<MobEffect> type, int duration, int level) {
        target.addEffect(new MobEffectInstance(type, duration, level, false, false, true));
    }

    private List<LivingEntity> nearby(
            ServerPlayer user, LivingEntity origin, int range, boolean throughWalls) {
        var targets = new ArrayList<LivingEntity>();
        for (var unit : session.guards.units()) if (unit.isAlive()) targets.add(unit);
        if (session.run.contested()) for (var m : session.runners.values()) targets.add(m.player);
        targets.removeIf(
                t ->
                        t == origin
                                || t == user
                                || t.distanceToSqr(origin) > range * range
                                || !throughWalls && !origin.hasLineOfSight(t));
        return targets;
    }

    static void move(LivingEntity target, LivingEntity from, double strength) {
        var unit =
                new Vec3(target.getX() - from.getX(), 0, target.getZ() - from.getZ()).normalize();
        double factor =
                1
                        - Math.clamp(
                                target.getAttributeValue(
                                        net.minecraft.world.entity.ai.attributes.Attributes
                                                .KNOCKBACK_RESISTANCE),
                                0,
                                1);
        target.push(unit.x * strength * factor, .24 * factor, unit.z * strength * factor);
        target.syncVelocity = true;
    }

    private void strike(ServerPlayer player, LivingEntity enemy, float damage) {
        if (resolving) return;
        resolving = true;
        try {
            enemy.hurtServer(
                    session.engine.level,
                    player.damageSources().indirectMagic(player, player),
                    damage);
        } finally {
            resolving = false;
        }
    }

    /**
     * Trigger once per real weapon impact. Secondary damage never recursively triggers another hit.
     */
    void impact(ServerPlayer player, LivingEntity victim, DamageSource cause, float actual) {
        if (resolving || actual <= 0 || !session.live || player == victim) return;
        var m = session.runners.get(player.getUUID());
        if (m == null || m.player != player || session.elapsed < m.nextProc) return;
        Goods weapon = m.bag.kit().weapon();
        if (weapon == null) return;
        boolean arrow = cause.getDirectEntity() instanceof AbstractArrow;
        boolean ranged = weapon.ranged();
        if (ranged != arrow
                || !arrow
                        && (cause.getDirectEntity() != player
                                || !weapon.key()
                                        .equals(
                                                RaidGear.key(
                                                        player.getMainHandItem(),
                                                        session.run.id())))) return;
        if (victim instanceof ServerPlayer other) {
            if (!session.run.contested() || !session.runners.containsKey(other.getUUID())) return;
        } else if (!victim.entityTags().contains(RaidGuards.TAG)) return;
        m.nextProc = session.elapsed + 12;
        switch (weapon) {
            case PULSE -> {
                move(victim, player, 1.15);
                for (var target : nearby(player, victim, 4, false)) move(target, victim, .92);
            }
            case SPARK -> {
                var targets = nearby(player, victim, 5, false);
                if (!targets.isEmpty()) {
                    var next = targets.getFirst();
                    strike(player, next, 4);
                    sparks(next);
                }
            }
            case FORGE -> victim.igniteForSeconds(3);
            case FROST -> effect(victim, MobEffects.SLOWNESS, 35, 3);
            case SIPHON -> {
                if (!(victim instanceof ServerPlayer)) player.heal(2);
            }
            case REPEL -> {
                move(victim, player, .95);
                effect(victim, MobEffects.SLOWNESS, 50, 1);
            }
            case ANCHOR -> {
                move(victim, player, -1.05);
                victim.stopUsingItem();
            }
            case ECHO -> effect(victim, MobEffects.GLOWING, 160, 0);
            case RAIL -> {
                /* Vanilla Piercing III lives on the crossbow. */
            }
            case BLOOM -> victim.igniteForSeconds(5);
            case GALE -> {
                effect(player, MobEffects.SPEED, 60, 1);
                effect(player, MobEffects.SLOW_FALLING, 80, 0);
            }
            case CHISEL -> {
                if (m.nextWeapon <= session.elapsed && session.guards.interrupt(victim)) {
                    m.nextWeapon = session.elapsed + 180;
                    session.message(m, "断奏凿 · 已打断蓄力");
                }
            }
            case FIREFLY -> {
                if (m.nextWeapon <= session.elapsed && !(victim instanceof ServerPlayer)) {
                    ServerPlayer patient = player;
                    for (var other : session.runners.values()) {
                        if (!session.run.contested()
                                && other.player.distanceToSqr(player) <= 64
                                && other.player.getHealth() < patient.getHealth())
                            patient = other.player;
                    }
                    if (patient.getHealth() < patient.getMaxHealth()) {
                        patient.heal(3);
                        m.nextWeapon = session.elapsed + 60;
                    }
                }
            }
            case VIGIL -> {
                if (m.nextWeapon <= session.elapsed && session.guards.named(victim)) {
                    m.nextWeapon = session.elapsed + 240;
                    effect(player, MobEffects.ABSORPTION, 120, 0);
                }
            }
            case TOW -> {
                move(victim, player, -.86);
                effect(victim, MobEffects.SLOWNESS, 30, 1);
            }
            case SILENCE -> {
                effect(victim, MobEffects.WEAKNESS, 60, 0);
                if (!(victim instanceof ServerPlayer)) {
                    disarmed.put(victim.getUUID(), session.elapsed + 36);
                    session.guards.interrupt(victim);
                }
            }
            case RAIN -> {
                effect(victim, MobEffects.GLOWING, 120, 0);
                for (var t : nearby(player, victim, 7, true)) effect(t, MobEffects.GLOWING, 120, 0);
            }
            case WASP -> {
                effect(victim, MobEffects.POISON, 60, 0);
                effect(victim, MobEffects.WEAKNESS, 60, 0);
            }
            default -> throw new IllegalStateException();
        }
        sparks(victim);
    }

    private void sparks(LivingEntity entity) {
        session.engine.level.sendParticles(
                ParticleTypes.ELECTRIC_SPARK,
                entity.getX(),
                entity.getY(.55),
                entity.getZ(),
                6,
                .32,
                .36,
                .32,
                .08);
    }

    boolean muted(UUID id) {
        var m = session.runners.get(id);
        return (m != null && m.silencedUntil > session.elapsed)
                || disarmed.getOrDefault(id, 0) > session.elapsed;
    }

    Vec3 distraction(LivingEntity enemy) {
        return session.elapsed < lureUntil && enemy.distanceToSqr(lure) < 16 * 16 ? lure : null;
    }

    boolean hidden(ServerPlayer player) {
        var runner = session.runners.get(player.getUUID());
        return runner != null && runner.hiddenUntil > session.elapsed;
    }

    void use(Runner m, InteractionHand hand, Goods tool) {
        var p = m.player;
        if (tool.cooldownSeconds() > 0) {
            session.powers.cast(m, tool);
            return;
        }
        if (tool.installable() || tool == Goods.BORER) {
            session.message(m, tool.use);
            return;
        }
        if (tool == Goods.BANDAGE && p.getHealth() >= p.getMaxHealth()) {
            session.message(m, "生命已满");
            return;
        }
        var action = RaidSupplies.prepare(session, m, tool);
        if (action == null || !session.belt.spend(m, tool)) return;
        switch (tool) {
            case SEEKER, WARD, QUIVER, CUTTER, MIRROR, AEGIS, SALT, HORN -> action.run();
            case CENSER -> {
                effect(p, MobEffects.FIRE_RESISTANCE, 160, 0);
                for (var enemy : nearby(p, p, 6, false)) enemy.igniteForSeconds(4);
            }
            case VORTEX -> {
                for (var enemy : nearby(p, p, 8, false)) {
                    move(enemy, p, -1.06);
                    effect(enemy, MobEffects.WEAKNESS, 70, 0);
                }
            }
            case BANDAGE -> p.heal(8);
            case SHIELD -> effect(p, MobEffects.ABSORPTION, 20 * 35, 1);
            case FLASH -> {
                for (var t : nearby(p, p, 8, false)) {
                    effect(t, MobEffects.SLOWNESS, 70, 2);
                    effect(t, MobEffects.WEAKNESS, 70, 1);
                }
            }
            case FLARE -> {
                for (var t : nearby(p, p, 24, true)) effect(t, MobEffects.GLOWING, 180, 0);
            }
            case SPRINT -> effect(p, MobEffects.SPEED, 20 * 14, 2);
            case BLAST -> {
                for (var t : nearby(p, p, 6, false)) {
                    strike(p, t, 8);
                    // ALLOW_DEATH can already have returned the victim to the lobby.
                    if (t.isAlive()
                            && (!(t instanceof ServerPlayer target)
                                    || session.engine.active(target) == session)) move(t, p, .9);
                }
            }
            case DECOY -> {
                lure = p.position();
                lureUntil = session.elapsed + 160;
            }
            case MEND -> {
                for (var user : session.runners.values()) {
                    if ((user == m || !session.run.contested())
                            && user.player.distanceToSqr(p) <= 64)
                        effect(user.player, MobEffects.REGENERATION, 160, 1);
                }
            }
            case COIL -> {
                for (var t : nearby(p, p, 8, false)) {
                    disarmed.put(t.getUUID(), session.elapsed + 70);
                    effect(t, MobEffects.WEAKNESS, 70, 4);
                }
            }
            case VEIL -> {
                m.hiddenUntil = session.elapsed + 160;
                effect(p, MobEffects.INVISIBILITY, 160, 0);
                for (var guard : session.guards.units())
                    if (guard.getTarget() == p) guard.setTarget(null);
            }
            case BEACON -> {
                m.bag.cancel();
                session.teleport(m);
            }
            case LAMP -> effect(p, MobEffects.NIGHT_VISION, 3600, 0);
            case JUMP -> {
                effect(p, MobEffects.JUMP_BOOST, 20 * 18, 1);
                effect(p, MobEffects.SLOW_FALLING, 20 * 18, 0);
            }
            case ANTIDOTE -> {
                p.removeEffect(MobEffects.POISON);
                p.removeEffect(MobEffects.SLOWNESS);
                p.removeEffect(MobEffects.WEAKNESS);
                disarmed.remove(p.getUUID());
                if (m.bag.kit().armor() == Goods.BULWARK)
                    effect(p, MobEffects.SLOWNESS, RaidMission.LIMIT - session.elapsed, 0);
            }
            case RATION -> {
                p.getFoodData().setFoodLevel(20);
                p.getFoodData().setSaturation(6);
                p.heal(4);
            }
            default -> throw new IllegalStateException();
        }
        session.message(m, "已使用 " + tool.title + " · " + tool.use);
        session.engine.level.sendParticles(
                ParticleTypes.HAPPY_VILLAGER,
                p.getX(),
                p.getY(0.6),
                p.getZ(),
                7,
                .45,
                .5,
                .45,
                .13);
    }
}
