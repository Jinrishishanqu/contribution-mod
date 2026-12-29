package cn.contribution.raid;

import cn.contribution.raid.RaidSession.Runner;

import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

/** Short-lived, per-deployment abilities. Nothing persists on an ItemStack or account. */
final class RaidOutfit {
    private int next;
    private int resting;
    private Vec3 step;
    private boolean rescued;
    private boolean open = true;
    private double distance;
    private int braceUntil, fireUntil, notice, strideAfter;
    private Vec3 last;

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
                RaidCombat.effect(p, MobEffects.SLOW_FALLING, 14, 0);
            }
            case REST, SANDWALK, SPIKES, NAUTILUS, MEDIC, STRIDER, BALLAST, REACH -> {}
            default -> throw new IllegalArgumentException("Unexpected armor");
        }
    }

    void tick(RaidSession s, Runner m) {
        int now = s.elapsed;
        var armor = m.bag.kit().armor();
        var p = m.player;
        if (armor == Goods.SANDWALK) {
            p.removeEffect(MobEffects.SLOWNESS);
            p.removeEffect(MobEffects.POISON);
        }
        if (armor == Goods.PARASOL && open) {
            var fall = p.getEffect(MobEffects.SLOW_FALLING);
            if (fall == null || fall.getDuration() <= 10)
                RaidCombat.effect(p, MobEffects.SLOW_FALLING, 14, 0);
        }
        if (armor == Goods.RUNNER) {
            var to = p.position();
            if (last != null && now >= strideAfter && distance < RaidFormation.SPRINT) {
                double dx = to.x - last.x, dz = to.z - last.z;
                distance =
                        RaidFormation.stride(
                                distance, dx * dx + dz * dz, to.y - last.y, p.onGround());
                if (distance >= RaidFormation.SPRINT
                        && m.bag.evacuation() == 0
                        && now >= m.messageUntil) s.message(m, "信使装已就绪 · 潜行右键终端冲刺");
            }
            last = to;
        }
        if (armor != Goods.REST) return;
        if (step == null || !p.onGround() || p.position().distanceToSqr(step) > .04) {
            step = p.position();
            resting = now + 100;
        } else if (now >= resting) {
            if (p.getHealth() < p.getMaxHealth()) p.heal(1);
            if (!s.run.contested() && p.isShiftKeyDown()) {
                for (var ally : s.runners.values()) {
                    var q = ally.player;
                    if (ally != m
                            && q.getHealth() < q.getMaxHealth()
                            && q.distanceToSqr(p) <= 9
                            && p.hasLineOfSight(q)) q.heal(1);
                }
            }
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

    static boolean manual(Goods armor) {
        return armor == Goods.RUNNER
                || armor == Goods.MEDIC
                || armor == Goods.BULWARK
                || armor == Goods.FIREFIGHTER
                || armor == Goods.PARASOL;
    }

    String hint(Goods armor, int now) {
        if (next > now) return "还需 " + ((next - now + 19) / 20) + " 秒";
        return switch (armor) {
            case RUNNER -> "里程 " + (int) distance + "/30 · 疾跑";
            case PARASOL -> open ? "收伞 · 关闭缓降" : "开伞 · 开启缓降";
            case BULWARK -> "架盾 · 正面掩护";
            case MEDIC -> "分血 · 治疗队友";
            case FIREFIGHTER -> "喷淋 · 集体防火";
            default -> "";
        };
    }

    void activate(RaidSession s, Runner m) {
        int now = s.elapsed;
        var p = m.player;
        var armor = m.bag.kit().armor();
        if (!manual(armor)
                || !armor.key()
                        .equals(
                                RaidGear.key(
                                        p.getItemBySlot(
                                                net.minecraft.world.entity.EquipmentSlot.CHEST),
                                        s.run.id()))) return;
        if (now < next) {
            s.message(m, armor.title + " · " + hint(armor, now));
            return;
        }
        switch (armor) {
            case BULWARK -> {
                if (!p.onGround()) {
                    s.message(m, "站稳后再架盾");
                    return;
                }
                braceUntil = now + 80;
                next = now + 400;
                s.message(m, "架盾 4 秒 · 保持潜行，面向来敌，队友站身后");
            }
            case RUNNER -> {
                if (distance < RaidFormation.SPRINT) {
                    s.message(m, "信使装 · 落地行进 " + (int) distance + "/30 格");
                    return;
                }
                distance = 0;
                strideAfter = now + 80;
                p.removeEffect(MobEffects.SLOWNESS);
                RaidCombat.effect(p, MobEffects.SPEED, 80, 2);
                s.message(m, "疾跑 · 清除迟缓，速度 III 持续 4 秒");
            }
            case PARASOL -> {
                open = !open;
                next = now + 30;
                var fall = p.getEffect(MobEffects.SLOW_FALLING);
                if (open) RaidCombat.effect(p, MobEffects.SLOW_FALLING, 14, 0);
                else if (fall != null && fall.getAmplifier() == 0 && fall.getDuration() <= 14)
                    p.removeEffect(MobEffects.SLOW_FALLING);
                s.message(m, open ? "开伞 · 自动缓降" : "收伞 · 留意掉落伤害，外部缓降仍有效");
            }
            case FIREFIGHTER -> {
                int protectedCount = 0;
                for (var peer : s.runners.values()) {
                    if (peer != m
                            && (s.run.contested()
                                    || peer.player.distanceToSqr(p) > 36
                                    || !p.hasLineOfSight(peer.player))) continue;
                    peer.player.clearFire();
                    peer.outfit.fireUntil = now + 120;
                    RaidCombat.effect(peer.player, MobEffects.FIRE_RESISTANCE, 120, 0);
                    protectedCount++;
                }
                next = now + 440;
                s.message(m, "喷淋 · " + protectedCount + " 人防火 6 秒，各抵一次火系蓄力");
            }
            case MEDIC -> {
                Runner ally = null;
                for (var peer : s.runners.values()) {
                    var q = peer.player;
                    if (peer == m
                            || s.run.contested()
                            || q.distanceToSqr(p) > 36
                            || !q.isAlive()
                            || q.getHealth() >= q.getMaxHealth()
                            || !p.hasLineOfSight(q)) continue;
                    if (ally == null || q.getHealth() < ally.player.getHealth()) ally = peer;
                }
                if (ally == null) {
                    s.message(m, "仅能分给 6 格内可见的受伤合作队友");
                    return;
                }
                var target = ally.player;
                float amount =
                        RaidFormation.transfer(
                                p.getHealth(),
                                target.getHealth(),
                                target.getMaxHealth(),
                                !s.run.contested());
                if (amount <= 0) {
                    s.message(m, "至少给自己留下 3 颗心");
                    return;
                }
                p.setHealth(p.getHealth() - amount);
                target.heal(amount);
                next = now + 160;
                s.message(m, "分给 " + target.getGameProfile().name() + " " + amount + " 点生命");
                s.message(ally, "灯医褂 · 收到 " + amount + " 点生命");
            }
            default -> throw new IllegalStateException();
        }
        m.maneuvers++;
    }

    boolean smother(RaidSession s, Runner m, RaidStrike skill) {
        if (fireUntil <= s.elapsed || skill.effect != RaidStrike.Effect.BURN) return false;
        fireUntil = 0;
        s.message(m, "喷淋抵消了" + skill.title);
        return true;
    }

    static boolean anchored(Runner m) {
        return m.bag.kit().armor() == Goods.BALLAST
                && m.player.isShiftKeyDown()
                && m.player.onGround();
    }

    static boolean blocks(RaidSession s, Runner member, LivingEntity enemy) {
        for (var defender : s.runners.values()) {
            if (defender.outfit.braceUntil <= s.elapsed || defender != member && s.run.contested())
                continue;
            var p = defender.player;
            var ally = member.player;
            if (!p.onGround() || !p.isShiftKeyDown() || Math.abs(p.getY() - ally.getY()) > 1.5)
                continue;
            var f = Vec3.directionFromRotation(0, p.getYRot());
            if (!RaidFormation.covers(
                    f.x,
                    f.z,
                    enemy.getX() - p.getX(),
                    enemy.getZ() - p.getZ(),
                    ally.getX() - p.getX(),
                    ally.getZ() - p.getZ(),
                    defender == member)) continue;
            if (defender != member && !p.hasLineOfSight(ally)) continue;
            if (s.elapsed >= member.outfit.notice) {
                s.message(member, defender == member ? "架盾 · 挡住正面攻击" : "队友为你挡住了攻击");
                member.outfit.notice = s.elapsed + 12;
            }
            return true;
        }
        return false;
    }
}
