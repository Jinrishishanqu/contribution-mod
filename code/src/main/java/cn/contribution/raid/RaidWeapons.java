package cn.contribution.raid;

import static cn.contribution.raid.RaidCombat.effect;
import static cn.contribution.raid.RaidCombat.move;

import cn.contribution.raid.RaidSession.Runner;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Physical weapon hits have already been validated against this run and its PvP rules. */
final class RaidWeapons {
    private final RaidSession game;

    RaidWeapons(RaidSession game) {
        this.game = game;
    }

    void hit(Runner m, LivingEntity victim, Goods weapon) {
        var player = m.player;
        int now = game.elapsed;
        boolean guard = victim instanceof Mob;
        var state = m.weapon;
        var id = victim.getUUID();
        switch (weapon) {
            case PULSE -> {
                move(victim, player, 1.15);
                for (var target : game.combat.nearby(player, victim, 4, false))
                    move(target, victim, .92);
            }
            case SPARK -> {
                if (!guard) break;
                var previous = state.mark(id, now, 80);
                effect(victim, MobEffects.GLOWING, 80, 0);
                if (previous != null && !id.equals(previous)) {
                    for (var candidate : game.guards.units()) {
                        if (!previous.equals(candidate.getUUID())
                                || !candidate.isAlive()
                                || candidate.distanceToSqr(victim) > 36
                                || !victim.hasLineOfSight(candidate)) continue;
                        arc(victim, candidate);
                        game.combat.strike(player, candidate, 5);
                        game.message(m, "电弧回跳 · 继续交替命中");
                        break;
                    }
                }
            }
            case FORGE -> {
                victim.igniteForSeconds(2);
                if (guard && state.heat(now) > 0)
                    game.message(m, weapon.title + " · " + state.hint(now, weapon));
            }
            case FROST -> {
                effect(victim, MobEffects.SLOWNESS, 35, 3);
                if (victim instanceof Mob unit
                        && !state.cooling(now)
                        && !game.guards.named(unit)
                        && state.pair(id, now, 60)
                        && unit.isAlive()) {
                    game.powers.freeze(unit, now + 40);
                    state.cool(now, 120);
                    game.message(m, "霜切 · 冻住 2 秒");
                }
            }
            case SIPHON -> {
                if (guard && state.pair(id, now, 60)) {
                    player.heal(3);
                    game.message(m, "汲能 · 连续两击，恢复生命");
                }
            }
            case REPEL -> {
                if (victim instanceof Mob unit
                        && !state.cooling(now)
                        && unit.isAlive()
                        && againstWall(player, unit)) {
                    if (game.guards.named(unit)) game.guards.pressure(unit, 4);
                    else game.powers.freeze(unit, now + 35);
                    state.cool(now, 100);
                    game.message(m, "气动镐 · 逼入墙角");
                }
                move(victim, player, .95);
                effect(victim, MobEffects.SLOWNESS, 50, 1);
            }
            case ANCHOR -> {
                move(victim, player, -1.05);
                victim.stopUsingItem();
            }
            case ECHO -> {
                effect(victim, MobEffects.GLOWING, 160, 0);
                if (guard && state.pair(id, now, 160)) {
                    var reload = RaidSupplies.arrows(game, m, 1);
                    if (reload != null) {
                        reload.run();
                        game.message(m, "回声 · 追击同一目标，返还 1 支箭");
                    }
                }
            }
            case RAIL -> {
                /* Vanilla Piercing III lives on the crossbow. */
            }
            case BLOOM -> {
                victim.igniteForSeconds(4);
                if (guard && player.distanceToSqr(victim) >= 144) {
                    for (var other : game.combat.nearby(player, victim, 4, false))
                        if (other instanceof Mob) other.igniteForSeconds(4);
                    game.message(m, "灼日 · 远射引燃周围守卫");
                }
            }
            case GALE -> {
                if (!state.cooling(now)) {
                    state.armStep(now);
                    game.message(m, "风痕 · 3 秒内落地右键后跃");
                }
            }
            case CHISEL -> {
                if (!state.cooling(now) && game.guards.interrupt(victim)) {
                    state.cool(now, 180);
                    game.message(m, "断奏凿 · 已打断蓄力");
                }
            }
            case FIREFLY -> {
                if (!state.cooling(now) && !(victim instanceof ServerPlayer)) {
                    ServerPlayer patient = player;
                    for (var other : game.runners.values()) {
                        if (!game.run.contested()
                                && other.player.distanceToSqr(player) <= 64
                                && other.player.getHealth() < patient.getHealth()
                                && player.hasLineOfSight(other.player)) patient = other.player;
                    }
                    if (patient.getHealth() < patient.getMaxHealth()) {
                        patient.heal(3);
                        state.cool(now, 60);
                    }
                }
            }
            case VIGIL -> {
                if (!state.cooling(now) && game.guards.casting(victim)) {
                    state.cool(now, 240);
                    effect(player, MobEffects.ABSORPTION, 120, 0);
                }
            }
            case TOW -> {
                if (guard
                        && player.isShiftKeyDown()
                        && player.hasLineOfSight(victim)
                        && player.distanceToSqr(victim) >= 16
                        && player.onGround()) {
                    m.bag.cancel();
                    move(player, victim, -1.12);
                    game.message(m, "牵潮 · 借力接近");
                } else {
                    move(victim, player, -.86);
                    effect(victim, MobEffects.SLOWNESS, 30, 1);
                }
            }
            case SILENCE -> {
                effect(victim, MobEffects.WEAKNESS, 60, 0);
                if (guard) {
                    if (!game.guards.named(victim)) game.combat.disarm(victim, 36);
                    else if (!state.cooling(now) && game.guards.interrupt(victim)) {
                        state.cool(now, 240);
                        game.message(m, "静弦 · 远程打断，冷却 12 秒");
                    }
                }
            }
            case RAIN -> {
                effect(victim, MobEffects.GLOWING, 120, 0);
                for (var t : game.combat.nearby(player, victim, 7, true))
                    effect(t, MobEffects.GLOWING, 120, 0);
            }
            case WASP -> {
                effect(victim, MobEffects.POISON, 60, 0);
                effect(victim, MobEffects.WEAKNESS, 60, 0);
            }
            default -> throw new IllegalStateException();
        }
    }

    static boolean manual(Goods weapon) {
        return weapon == Goods.FORGE || weapon == Goods.GALE || weapon == Goods.ANCHOR;
    }

    void use(Runner m, Goods weapon) {
        if (!manual(weapon)) return;
        int now = game.elapsed;
        var state = m.weapon;
        var p = m.player;
        if (game.combat.muted(p.getUUID())) {
            game.message(m, "凝时期间不能出招");
            return;
        }
        if (state.cooling(now) || weapon != Goods.ANCHOR && !state.armed(now, weapon)) {
            game.message(m, weapon.title + " · " + state.hint(now, weapon));
            return;
        }
        switch (weapon) {
            case ANCHOR -> {
                Mob target = null;
                double best = Double.NEGATIVE_INFINITY;
                for (var u : game.guards.units()) {
                    if (!u.isAlive() || game.guards.named(u) || u.distanceToSqr(p) > 100) continue;
                    double score = alignment(p, u);
                    if (score > best && score >= .965 && p.hasLineOfSight(u)) {
                        best = score;
                        target = u;
                    }
                }
                if (target == null) {
                    game.message(m, "对准 10 格内可见的普通守卫");
                    return;
                }
                arc(p, target);
                target.getNavigation().stop();
                target.stopUsingItem();
                move(target, p, -1.32);
                game.combat.disarm(target, 20);
                state.cool(now, 140);
                game.message(m, "锚钩 · 牵回，封招 1 秒");
            }
            case FORGE -> {
                int hits = 0;
                // A secondary strike may kill an actor and remove it from the encounter list.
                for (var u : java.util.List.copyOf(game.guards.units())) {
                    if (!u.isAlive()
                            || u.distanceToSqr(p) > 36
                            || alignment(p, u) < .70710678
                            || !p.hasLineOfSight(u)) continue;
                    u.igniteForSeconds(4);
                    game.engine.level.sendParticles(
                            ParticleTypes.FLAME,
                            u.getX(),
                            u.getY(.6),
                            u.getZ(),
                            12,
                            .36,
                            .45,
                            .36,
                            .04);
                    game.combat.strike(p, u, 5);
                    hits++;
                }
                if (hits == 0) {
                    game.message(m, "前方 6 格内没有守卫 · 保留炉温");
                    return;
                }
                state.cool(now, 120);
                game.message(m, "喷焰 · 命中 " + hits + " 名守卫");
            }
            case GALE -> {
                if (!p.onGround() || p.isPassenger()) {
                    game.message(m, "落地后再后跃");
                    return;
                }
                var look = Vec3.directionFromRotation(0, p.getYRot());
                m.bag.cancel();
                p.setDeltaMovement(-look.x * .95, .39, -look.z * .95);
                p.syncVelocity = true;
                effect(p, MobEffects.SLOW_FALLING, 30, 0);
                state.cool(now, 100);
                game.message(m, "后跃 · 短时缓降");
            }
            default -> throw new IllegalStateException();
        }
        m.maneuvers++;
    }

    private static double alignment(ServerPlayer p, LivingEntity target) {
        var to =
                target.position()
                        .add(0, target.getBbHeight() * .62, 0)
                        .subtract(p.getEyePosition());
        return p.getLookAngle().dot(to.normalize());
    }

    private boolean againstWall(ServerPlayer player, Mob target) {
        var diff = target.position().subtract(player.position());
        var from = target.position().add(0, .88, 0);
        var to = from.add(new Vec3(diff.x, 0, diff.z).normalize().scale(1.65));
        return game.engine
                        .level
                        .clip(
                                new ClipContext(
                                        from,
                                        to,
                                        ClipContext.Block.COLLIDER,
                                        ClipContext.Fluid.NONE,
                                        target))
                        .getType()
                == HitResult.Type.BLOCK;
    }

    private void arc(LivingEntity a, LivingEntity b) {
        var start = a.position().add(0, a.getBbHeight() * .55, 0);
        var end = b.position().add(0, b.getBbHeight() * .55, 0);
        for (int i = 1; i < 9; i++) {
            var v = start.lerp(end, i / 9.);
            game.engine.level.sendParticles(
                    ParticleTypes.ELECTRIC_SPARK, v.x, v.y, v.z, 2, .05, .05, .05, .01);
        }
    }
}
