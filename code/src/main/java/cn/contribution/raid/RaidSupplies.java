package cn.contribution.raid;

import cn.contribution.raid.RaidSession.Runner;
import cn.contribution.raid.world.RaidLayout.Kind;
import cn.contribution.raid.world.RaidLayout.Site;

import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.Items;

import java.util.Set;

/** Resolve targets first. A failed search or the first mirror use cannot lose a warehouse item. */
final class RaidSupplies {
    private static final Runnable STANDARD = () -> {};

    private RaidSupplies() {}

    static Runnable prepare(RaidSession game, Runner m, Goods tool) {
        return switch (tool) {
            case SEEKER -> find(game, m, false);
            case CUTTER -> find(game, m, true);
            case MIRROR -> mirror(game, m);
            case QUIVER -> arrows(game, m, 18);
            case WARD -> () -> m.wardUntil = game.elapsed + 600;
            case AEGIS -> () -> m.deflectUntil = game.elapsed + 200;
            case SALT, HORN -> () -> support(game, m, tool);
            default -> STANDARD;
        };
    }

    private static Runnable find(RaidSession game, Runner m, boolean door) {
        var ground = game.ground;
        var p = m.player;
        double x = p.getX() - ground.x() - .5, z = p.getZ() - ground.z() - .5;
        Site closest = null;
        double range = door ? 8 : Double.MAX_VALUE;
        for (var site : ground.layout().sites().values()) {
            if (door
                    ? site.kind() != Kind.SHUTTER
                    : (site.kind() != Kind.CACHE && site.kind() != Kind.LOFT) || site.value() != 1)
                continue;
            if (game.mission.opened(site.at())) continue;
            double d = site.at().distance(x, z);
            if (d <= range) {
                range = d;
                closest = site;
            }
        }
        if (closest == null) {
            game.message(m, door ? "附近 8 格没有封板 · 未消耗" : "没有未搜的设备柜 · 未消耗");
            return null;
        }
        Site target = closest;
        if (!door) return () -> game.navigate(m, target);
        return () -> {
            for (var site : ground.layout().sites().values()) {
                if (site.kind() != Kind.SHUTTER) continue;
                int dx = Math.abs(site.at().x() - target.at().x());
                int dz = Math.abs(site.at().z() - target.at().z());
                if ((dx == 0 || dz == 0) && dx + dz <= 2) game.fieldworks.remove(m, site);
            }
        };
    }

    static Runnable arrows(RaidSession game, Runner m, int amount) {
        var inventory = m.player.getInventory();
        var stack = inventory.getItem(9);
        if (!stack.isEmpty()
                && (!stack.is(Items.ARROW)
                        || !"arrows".equals(RaidGear.key(stack, game.run.id()))
                        || stack.getCount() + amount > stack.getMaxStackSize())) {
            game.message(m, "箭槽无法补充 · 未消耗");
            return null;
        }
        return () -> {
            var extra = RaidGear.make(game.run.id(), "arrows", "arrow", "巡检箭", "仅供本次行动");
            extra.setCount(stack.getCount() + amount);
            inventory.setItem(9, extra);
            m.player.inventoryMenu.broadcastFullState();
        };
    }

    private static Runnable mirror(RaidSession game, Runner m) {
        var p = m.player;
        if (m.anchor == null) {
            if (!p.onGround()
                    || p.level() != game.engine.level
                    || !game.ground.contains(p.getX(), p.getY(), p.getZ())) {
                game.message(m, "站稳后再标记 · 未消耗");
                return null;
            }
            m.anchor = p.position();
            game.message(m, "已标记位置 · 再用一次返回，才会消耗镜子");
            return null;
        }
        var point = m.anchor;
        if (!game.engine.level.noCollision(
                p, p.getBoundingBox().move(point.subtract(p.position())))) {
            game.message(m, "返回点受阻 · 未消耗");
            return null;
        }
        return () -> {
            m.bag.cancel();
            p.teleportTo(
                    game.engine.level,
                    point.x,
                    point.y,
                    point.z,
                    Set.of(),
                    p.getYRot(),
                    p.getXRot(),
                    true);
            p.setDeltaMovement(0, 0, 0);
            p.resetFallDistance();
            m.anchor = null;
        };
    }

    private static void support(RaidSession game, Runner m, Goods tool) {
        for (var other : game.runners.values()) {
            if (other != m && (game.run.contested() || other.player.distanceToSqr(m.player) > 100))
                continue;
            var p = other.player;
            if (tool == Goods.HORN) {
                RaidCombat.effect(p, MobEffects.SPEED, 240, 1);
                if (other.bag.cargo().stream().anyMatch(g -> g.type == Goods.Type.RELIC))
                    RaidCombat.effect(p, MobEffects.RESISTANCE, 120, 0);
            } else {
                p.clearFire();
                p.removeEffect(MobEffects.SLOWNESS);
                p.removeEffect(MobEffects.WEAKNESS);
                if (other.bag.kit().armor() == Goods.BULWARK)
                    RaidCombat.effect(p, MobEffects.SLOWNESS, RaidMission.LIMIT - game.elapsed, 0);
            }
        }
    }
}
