package cn.contribution.raid;

import cn.contribution.raid.RaidSession.Runner;
import cn.contribution.raid.world.RaidLayout.Kind;
import cn.contribution.raid.world.RaidLayout.Site;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.Vec3;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;

/** Reusable powers are bound to the wielder's run. Swapping stacks cannot refresh a cooldown. */
final class RaidPowers {
    private final RaidSession game;
    private final Map<Mob, Integer> frozen = new IdentityHashMap<>();

    RaidPowers(RaidSession game) {
        this.game = game;
    }

    void cast(Runner m, Goods item) {
        int remaining = m.cooldown.getOrDefault(item, 0) - game.elapsed;
        if (remaining > 0) {
            game.message(m, item.title + " · 还需 " + (remaining + 19) / 20 + " 秒");
            return;
        }
        String text =
                switch (item) {
                    case ZEPHYR -> leap(m);
                    case SWITCH -> swap(m);
                    case PROSPECT -> locate(m);
                    case STILL -> pause(m);
                    case PARRY -> {
                        m.parryUntil = game.elapsed + 30;
                        yield "迎击 · 1.5 秒内格挡一次敌袭";
                    }
                    default -> throw new IllegalArgumentException("No power");
                };
        if (text == null) return;
        int ticks = item.cooldownSeconds() * 20;
        m.cooldown.put(item, game.elapsed + ticks);
        m.player.getCooldowns().addCooldown(RaidEquipment.group(item), ticks);
        game.message(m, text + " · 冷却 " + item.cooldownSeconds() + " 秒");
        sparks(m.player);
    }

    private void sparks(LivingEntity p) {
        game.engine.level.sendParticles(
                ParticleTypes.END_ROD, p.getX(), p.getY(.5), p.getZ(), 12, .42, .45, .42, .03);
    }

    private String leap(Runner m) {
        var p = m.player;
        if (!p.onGround() || p.isPassenger()) {
            game.message(m, "落地后再起跳");
            return null;
        }
        var look = p.getLookAngle();
        var v = new Vec3(look.x, 0, look.z).normalize();
        m.bag.cancel();
        p.setDeltaMovement(v.x * 1.14, .69, v.z * 1.14);
        p.syncVelocity = true;
        RaidCombat.effect(p, MobEffects.SLOW_FALLING, 56, 0);
        return "折风 · 顺着朝向滑翔";
    }

    private String swap(Runner m) {
        var p = m.player;
        Mob near = null;
        double nearest = 12 * 12;
        var view = p.getLookAngle();
        for (var mob : game.guards.units()) {
            double d = p.distanceToSqr(mob);
            if (d > nearest
                    || d < 1
                    || !mob.isAlive()
                    || game.guards.named(mob)
                    || !mob.getEyePosition()
                            .subtract(p.getEyePosition())
                            .normalize()
                            .closerThan(view, .22)
                    || !p.hasLineOfSight(mob)) continue;
            nearest = d;
            near = mob;
        }
        if (near == null || !p.onGround() || !near.onGround() || !safe(p, near) || !safe(near, p)) {
            game.message(m, "对准 12 格内的普通守卫 · 双方都要站稳且落点无阻挡");
            return null;
        }
        var dest = near.position();
        var start = p.position();
        m.bag.cancel();
        near.getNavigation().stop();
        near.teleportTo(start.x, start.y, start.z);
        p.teleportTo(
                game.engine.level,
                dest.x,
                dest.y,
                dest.z,
                Set.of(),
                p.getYRot(),
                p.getXRot(),
                true);
        p.setDeltaMovement(0, 0, 0);
        near.setDeltaMovement(0, 0, 0);
        p.resetFallDistance();
        RaidCombat.effect(p, MobEffects.GLOWING, 80, 0);
        sparks(near);
        return "移形 · 你会发光 4 秒";
    }

    private boolean safe(LivingEntity who, LivingEntity there) {
        var pos = there.position();
        if (!game.ground.contains(pos.x, pos.y, pos.z) || who.isPassenger() || who.isVehicle())
            return false;
        var box = who.getBoundingBox().move(pos.subtract(who.position()));
        return !game.engine.level.getBlockCollisions(who, box).iterator().hasNext()
                && game.engine
                        .level
                        .getEntities(
                                who,
                                box,
                                other ->
                                        other != there
                                                && other instanceof LivingEntity
                                                && other.isAlive())
                        .isEmpty();
    }

    private String locate(Runner m) {
        boolean cache = m.player.isShiftKeyDown();
        Site closest = null;
        double range = Double.MAX_VALUE;
        var pos = m.player.position();
        for (var site : game.ground.layout().sites().values()) {
            if (cache
                    ? (site.kind() != Kind.CACHE && site.kind() != Kind.LOFT)
                            || site.value() != 1
                            || game.mission.opened(site.at())
                    : !game.mission.buried(site)) continue;
            double d =
                    site.at().distance(pos.x - game.ground.x() - .5, pos.z - game.ground.z() - .5);
            if (d < range) {
                closest = site;
                range = d;
            }
        }
        if (closest == null
                || game.mission.retreat(
                        game.elapsed, pos.x - game.ground.x() - .5, pos.z - game.ground.z() - .5)) {
            game.message(m, "没有可追踪的目标或已进入返程时间");
            return null;
        }
        game.navigate(m, closest);
        return closest.name() + " · " + Math.round(range) + " 格";
    }

    private String pause(Runner m) {
        int n = 0;
        int until = game.elapsed + 80;
        for (var unit : game.guards.units()) {
            if (!unit.isAlive()
                    || unit.distanceToSqr(m.player) > 64
                    || game.guards.named(unit)
                    || !m.player.hasLineOfSight(unit)) continue;
            freeze(unit, until);
            n++;
        }
        if (n == 0) {
            game.message(m, "附近没有可见的普通守卫 · 未进入冷却");
            return null;
        }
        m.silencedUntil = until;
        return "凝时 · 暂停 " + n + " 名守卫，4 秒内你不能攻击";
    }

    void freeze(Mob unit, int until) {
        unit.getNavigation().stop();
        unit.stopUsingItem();
        unit.setNoAi(true);
        unit.setDeltaMovement(Vec3.ZERO);
        frozen.merge(unit, until, Math::max);
        sparks(unit);
    }

    private record Wire(Vec3 at, int until) {}

    private final Map<Runner, Wire> wires = new IdentityHashMap<>();

    Runnable snare(Runner m) {
        if (!m.player.onGround() || wires.containsKey(m)) {
            game.message(m, "先站稳，每人只能布置一条绊索 · 未消耗");
            return null;
        }
        var wire = new Wire(m.player.position(), game.elapsed + 900);
        return () -> {
            wires.put(m, wire);
            game.message(m, "已布绊索 · 45 秒内拦住一个普通守卫");
        };
    }

    private boolean tripped(Wire wire) {
        if (game.elapsed >= wire.until) return true;
        var at = wire.at;
        if (game.elapsed % 20 == 0)
            game.engine.level.sendParticles(
                    ParticleTypes.ELECTRIC_SPARK, at.x, at.y + .12, at.z, 5, .5, 0, .5, 0);
        for (var mob : game.guards.units()) {
            if (!mob.isAlive()
                    || mob.isNoAi()
                    || game.guards.named(mob)
                    || mob.distanceToSqr(at) > 2.25
                    || Math.abs(mob.getY() - at.y) > .6) continue;
            var line =
                    new net.minecraft.world.level.ClipContext(
                            at.add(0, .25, 0),
                            mob.getEyePosition(),
                            net.minecraft.world.level.ClipContext.Block.COLLIDER,
                            net.minecraft.world.level.ClipContext.Fluid.NONE,
                            mob);
            if (game.engine.level.clip(line).getType()
                    != net.minecraft.world.phys.HitResult.Type.MISS) continue;
            freeze(mob, game.elapsed + 100);
            return true;
        }
        return false;
    }

    boolean frozen(Mob guard) {
        return frozen.containsKey(guard);
    }

    void tick() {
        if (!wires.isEmpty() && game.elapsed % 5 == 0) wires.values().removeIf(this::tripped);
        if (frozen.isEmpty()) return;
        frozen.entrySet()
                .removeIf(
                        e -> {
                            if (!e.getKey().isAlive()) return true;
                            if (e.getValue() > game.elapsed) return false;
                            e.getKey().setNoAi(false);
                            return true;
                        });
    }

    boolean guard(Runner m) {
        if (m == null || m.parryUntil <= game.elapsed) return false;
        m.parryUntil = 0;
        for (var runner : game.runners.values()) {
            if (runner != m
                    && (game.run.contested()
                            || runner.player.distanceToSqr(m.player) > 64
                            || !m.player.hasLineOfSight(runner.player))) continue;
            RaidCombat.effect(runner.player, MobEffects.ABSORPTION, 120, 0);
            sparks(runner.player);
        }
        game.message(m, "回响 · 格挡成功，附近友方获得 2 颗吸收心");
        return true;
    }

    void leave(Runner m) {
        wires.remove(m);
        for (var item : m.cooldown.keySet())
            m.player.getCooldowns().removeCooldown(RaidEquipment.group(item));
    }
}
