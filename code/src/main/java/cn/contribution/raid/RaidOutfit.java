package cn.contribution.raid;

import cn.contribution.raid.RaidSession.Runner;

import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

/** Short-lived, per-deployment passives. Nothing persists on an ItemStack or account. */
final class RaidOutfit {
    private int next;
    private int resting;
    private Vec3 step;
    private boolean rescued;

    void wear(Runner m) {
        var armor = m.bag.kit().armor();
        if (armor == null) return;
        int time = RaidMission.LIMIT;
        var p = m.player;
        switch (armor) {
            case SCOUT -> RaidCombat.effect(p, MobEffects.NIGHT_VISION, time + 240, 0);
            case RUNNER -> RaidCombat.effect(p, MobEffects.SPEED, time, 0);
            case BULWARK -> RaidCombat.effect(p, MobEffects.SLOWNESS, time, 0);
            case FIREFIGHTER -> RaidCombat.effect(p, MobEffects.FIRE_RESISTANCE, time, 0);
            case PARASOL -> {
                RaidCombat.effect(p, MobEffects.JUMP_BOOST, time, 1);
                RaidCombat.effect(p, MobEffects.SLOW_FALLING, time, 0);
            }
            case REST, SANDWALK, SPIKES, NAUTILUS, MEDIC, STRIDER, BALLAST, REACH -> {}
            default -> throw new IllegalArgumentException("Unexpected armor");
        }
    }

    void tick(Runner m, int now) {
        var armor = m.bag.kit().armor();
        var p = m.player;
        if (armor == Goods.SANDWALK) {
            p.removeEffect(MobEffects.SLOWNESS);
            p.removeEffect(MobEffects.POISON);
        }
        if (armor != Goods.REST) return;
        if (step == null || !p.onGround() || p.position().distanceToSqr(step) > .04) {
            step = p.position();
            resting = now + 100;
        } else if (now >= resting) {
            if (p.getHealth() < p.getMaxHealth()) p.heal(1);
            resting = now + 40;
        }
    }

    void hurt(RaidSession s, Runner m, LivingEntity attacker) {
        var p = m.player;
        var armor = m.bag.kit().armor();
        if (armor == Goods.REST) step = null;
        if (armor == Goods.SPIKES
                && attacker != null
                && attacker != p
                && attacker.distanceToSqr(p) <= 16
                && s.elapsed >= next) {
            RaidCombat.move(attacker, p, 1.1);
            next = s.elapsed + 100;
        }
        if (armor == Goods.NAUTILUS
                && !rescued
                && p.getHealth() <= p.getMaxHealth() / 2
                && p.getHealth() > 0) {
            rescued = true;
            RaidCombat.effect(p, MobEffects.ABSORPTION, 240, 1);
            RaidCombat.effect(p, MobEffects.RESISTANCE, 100, 0);
            s.message(m, "深潜甲应急气囊已触发");
        }
    }

    static boolean canAid(RaidSession s, Runner m) {
        if (m.player.getHealth() < m.player.getMaxHealth()) return true;
        if (m.bag.kit().armor() != Goods.MEDIC || s.run.contested()) return false;
        for (var other : s.runners.values())
            if (other.player.getHealth() < other.player.getMaxHealth()
                    && other.player.distanceToSqr(m.player) <= 64) return true;
        return false;
    }

    static void aid(RaidSession s, Runner m) {
        if (m.bag.kit().armor() != Goods.MEDIC) {
            m.player.heal(6);
            return;
        }
        for (var other : s.runners.values()) {
            if (other == m) other.player.heal(10);
            else if (!s.run.contested() && other.player.distanceToSqr(m.player) <= 64)
                other.player.heal(5);
        }
    }
}
