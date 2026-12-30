package cn.contribution.raid;

import cn.contribution.text.DisplayText;

import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.BossEvent;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.UUID;

/** Explicit wind-up, locked footprint, interrupted recovery and a one-way second phase. */
final class RaidOverseer implements AutoCloseable {
    final Mob mob;
    final RaidThreat enemy;
    private final int projectionSlot;
    private final RaidSession session;
    private final ServerBossEvent health;
    private final RaidRegalia ornaments;
    private final int threshold;
    private final RaidPursuit gait;
    private final RaidResponse response = new RaidResponse();
    private RaidStrike.Aim dashCast;
    private boolean dashMiss;
    private UUID answered;
    private UUID polarity;

    private final RaidTactics tactics = new RaidTactics();
    private int fireAt, next, cycle, recoverUntil, dashLeft, pursueUntil;
    private UUID focus;
    private RaidRemnant groundEffect;
    private double markX, markY, markZ;
    private float pressure;
    private RaidStrike.Aim cast;
    private Vec3 dash;
    private Display.ItemDisplay warning;
    private boolean closed, angry, follow;
    private int cancelHint, windupStart, recoveredAt, contactWarning;
    private boolean staggered;
    private RaidMotion.Action skillMotion = RaidMotion.Action.OPENING;

    RaidOverseer(RaidSession session, Mob mob, RaidThreat enemy, int projectionSlot) {
        this.projectionSlot = projectionSlot;
        this.session = session;
        this.mob = mob;
        this.enemy = enemy;
        threshold = session.guards.stagger(enemy);
        ornaments = new RaidRegalia(session, mob, enemy);
        gait = new RaidPursuit(session, enemy, mob, ornaments);
        health =
                enemy.boss()
                        ? new ServerBossEvent(
                                mob.getUUID(),
                                DisplayText.of(enemy.title),
                                BossEvent.BossBarColor.RED,
                                BossEvent.BossBarOverlay.PROGRESS)
                        : null;
        name();
        updateBar();
    }

    void tick() {
        int now = session.elapsed;
        if (closed) return;
        if (!mob.isAlive()) {
            close();
            return;
        }
        if (dashLeft > 0) travel(now);
        // A just-tracked body must assemble on the first tick after pairing. Waiting for
        // another decision could leave the player looking at the tell alone for 200 ms.
        boolean changed = mob instanceof RaidBody body && body.consumeTrackingChange();
        if (now % 5 != 0) {
            if (changed) updateBar();
            return;
        }
        try {
            decide(now);
        } finally {
            if (!closed) updateBar();
        }
    }

    private void decide(int now) {
        if (groundEffect != null) advanceEffect(now);
        if (closed || session.closed || !mob.isAlive()) return;
        if (enemy.hunts() && (cast != null || pursueUntil > now)) checkSight(now);
        if (pursueUntil != 0 && now >= pursueUntil) {
            pursueUntil = 0;
            if (cast == null && recoverUntil == 0) name();
        }
        if (enemy == RaidThreat.SMITH
                && gait.biteAt() == 0
                && now % 20 == 0
                && cast == null
                && recoverUntil == 0
                && health != null
                && !health.getPlayers().isEmpty()) name();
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
        boolean muted = session.combat.muted(mob.getUUID());
        boolean lured = session.combat.distraction(mob) != null;
        if (gait.biteAt() > 0) {
            if (gait.resolve(now, muted || lured) && !closed) name();
            return;
        }
        if (muted || lured) {
            if (cast != null) interrupt();
            else if (lured) gait.steer(now, angry, false);
            return;
        }
        if (cast != null) {
            if (response.sampling(now))
                for (var member : session.runners.values()) {
                    var p = member.player;
                    response.sample(
                            p.getUUID(),
                            now,
                            p.onGround(),
                            p.getX(),
                            p.getY(),
                            p.getZ(),
                            p.isSprinting());
                }
            if (now >= fireAt) release(now);
            else {
                int remaining = fireAt - now;
                if (remaining % 10 == 0) outline(cast);
                if (remaining == 20 || remaining == 10) status();
                if (remaining == response.type().lead) prompt();
            }
            return;
        }
        if (now < next || (mob.hasHome() && !mob.isWithinHome())) {
            gait.steer(now, angry, next - now >= 20);
            return;
        }
        var spell = RaidTactics.next(enemy, cycle, pumps(), pursueUntil > now);
        var target = choose(spell);
        if (target == null
                && enemy.boss()
                && (enemy == RaidThreat.ADMIRAL
                        || enemy == RaidThreat.FOREMAN
                        || enemy == RaidThreat.PHARAOH)
                && spell == enemy.opener) {
            spell = enemy.finisher;
            target = choose(spell);
        }
        if (target == null) {
            gait.steer(now, angry, true);
            return;
        }
        spell = RaidTactics.atRange(spell, mob.distanceToSqr(target));
        cycle = spell == enemy.opener ? 1 : 0;
        focus = target.getUUID();
        pursueUntil = 0;
        tactics.lost(now, true);
        charge(spell, target.getX(), target.getY(), target.getZ(), false, now);
    }

    private int pumps() {
        return (session.mission.controlled(-1) ? 1 : 0) + (session.mission.controlled(1) ? 1 : 0);
    }

    private void checkSight(int now) {
        var marked = session.runners.get(focus);
        boolean visible =
                marked != null
                        && !session.combat.hidden(marked.player)
                        && mob.distanceToSqr(marked.player) <= 16 * 16
                        && mob.hasLineOfSight(marked.player);
        if (tactics.lost(now, visible)) {
            pursueUntil = 0;
            mob.removeEffect(MobEffects.SPEED);
            counter(focus, now, 55, "追缉中断");
        }
    }

    private void counter(UUID who, int now, int duration, String reason) {
        var member = session.runners.get(who);
        if (member != null) {
            member.counters++;
            if (member.encounters != null) member.encounters.counter(enemy);
            session.message(member, reason + " · 现在反击");
        }
        recover(now, duration, reason);
    }

    private void advanceEffect(int now) {
        var result = groundEffect.tick(session, mob, enemy == RaidThreat.ADMIRAL);
        if (closed || session.closed || groundEffect == null) return;
        if (result == RaidRemnant.Result.WAIT) return;
        var actor = groundEffect.presser();
        groundEffect.close();
        groundEffect = null;
        switch (result) {
            case FROZEN -> counter(focus, now, 60, "踏冰封冻");
            case TRAMPLED -> counter(actor, now, 55, "根系断裂");
            case BLOOM -> {
                mob.heal(enemy.boss() ? (angry ? 6 : 4) : 3);
                announce("绿芽开花 · " + enemy.title + " 恢复生命");
            }
            default -> {}
        }
        if (cast == null && recoverUntil == 0) name();
    }

    private void updateBar() {
        boolean nearby = false;
        for (var m : session.runners.values()) {
            double d = m.player.distanceToSqr(mob);
            if (d <= 40 * 40) nearby = true;
            if (d <= 12 * 12 && m.encounters != null) m.encounters.approach(enemy);
            if (health == null) continue;
            if (d <= 24 * 24) {
                if (!health.getPlayers().contains(m.player)) health.addPlayer(m.player);
            } else removeViewer(m.player);
        }
        if (health != null && nearby) {
            health.setProgress(mob.getHealth() / mob.getMaxHealth());
            if (gait.biteAt() != 0 && contactWarning != gait.biteAt()) {
                contactWarning = gait.biteAt();
                health.setName(DisplayText.of(enemy.title + " · " + gait.warning() + " · 躲开正面"));
            }
        }
        ornaments.update(
                nearby,
                angry,
                gait.biteAt() != 0 ? RaidMotion.Action.CONTACT : skillMotion,
                gait.biteAt() != 0 ? gait.biteAt() - 15 : windupStart,
                cast == null ? gait.biteAt() : fireAt,
                recoveredAt,
                recoverUntil,
                staggered,
                dashLeft > 0);
    }

    private ServerPlayer choose(RaidStrike spell) {
        ServerPlayer best = null;
        double score = -Double.MAX_VALUE, range = spell.shape.reach * spell.shape.reach;
        for (var member : session.runners.values()) {
            var p = member.player;
            if (enemy.hunts() && pursueUntil > session.elapsed && !p.getUUID().equals(focus))
                continue;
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
        String label = enemy.title + (angry ? enemy.boss() ? " · 二阶段" : " · 独守" : "");
        if (enemy.shield()) label += angry ? " · 正面半圈挡箭" : " · 正面挡箭";
        if (groundEffect != null) label += " · " + groundCue();
        if (enemy == RaidThreat.SMITH) label += " · " + temperature();
        if (pursueUntil > session.elapsed) label += " · 追缉，绕墙";
        mob.setCustomName(
                DisplayText.of(label)
                        .withStyle(enemy.boss() ? ChatFormatting.RED : ChatFormatting.GOLD));
        if (health != null) health.setName(DisplayText.of(label));
    }

    private String groundCue() {
        return switch (enemy) {
            case HARPOON, AURORA -> "远离冰面";
            case CRUCIBLE, LADLE -> "离开半径 3 格的火池";
            case PALIMPSEST -> "远离墨池";
            case SPIDER, INSULATOR, KELP -> "绕开缠足残痕";
            case ADMIRAL -> "引船长回踩冰面";
            default -> "回到绿芽潜行压住";
        };
    }

    private String temperature() {
        int pumps = pumps();
        return pumps == 2 ? "双泵已冷却" : "炉温 " + tactics.heat() + "/" + (2 + pumps);
    }

    private String cue(RaidStrike spell, boolean marked) {
        if (enemy.hunts() && !enemy.boss()) return "躲墙后半秒断锁";
        if (response.type() != RaidResponse.Challenge.FOOTWORK) return response.type().cue;

        return switch (spell) {
            case TRACK,
                    RAM,
                    TROLLEY_OPEN,
                    SLEIGH_OPEN,
                    SOLSTICE_OPEN,
                    HAMMERHEAD_OPEN,
                    FIREWORK_OPEN ->
                    "横移引撞墙";
            case GANTRY_OPEN -> angry ? "离开，旧位再压一次" : "躲开使吊索脱扣";
            case GANTRY_RETURN -> "离开旧钩印，沿斜角退出";
            case DYNAMO_RETURN -> "贴近内圈给磁极放电";
            case ICECLAW_OPEN -> "侧后破钳，或绕到背后";
            case AURORA_OPEN -> "横移，等滑行结束";
            case BELLOWS_OPEN -> "横移绕到风箱背后";
            case BELLOWS_RETURN -> "贴背让风箱泄压";
            case CRUCIBLE_OPEN -> "绕到侧面，离原位三格外";
            case CRUCIBLE_RETURN -> groundEffect == null ? "横移躲长斑，落地后留火" : "横移出长斑，绕开旧火池";
            case QUARTZ_OPEN -> "走进两道角印之间";
            case SARCOPHAGUS_OPEN -> "内圈潜行近战压盖";
            case SPINDLE_OPEN -> "箭射丝轴，或进网心";
            case LADLE_OPEN -> "离开原位三格，避开复燃";
            case SNAP_OPEN -> "进入花心再骗咬";
            case STINGER_OPEN -> "斜退出菱印，尾针会扎地";
            case TURTLE_OPEN -> "贴壳后沿直线躲斜波";
            case VIXEN_OPEN -> "横移，狐火会回到旧位";
            case VIXEN_RETURN -> "旧影引爆，沿正方向走";
            case PALIMPSEST_OPEN -> "离开墨池，贴近诱反噬";
            case PALIMPSEST_RETURN, SNAP_RETURN, INK -> "贴身诱导，走开让它中招";
            case ASTROLABE_OPEN -> "走三线之间，下一拍右转";
            case ASTROLABE_RETURN -> "已转九十度，走中线";
            case ICE -> "退到四格外，冰在旧位";
            case SLEET -> "引船长回踩冰面";
            case FURNACE ->
                    (pumps() < 2 && tactics.heat() + (angry ? 2 : 1) >= 2 + pumps() ? "将连十字" : "绕背")
                            + " · "
                            + temperature();
            case THORN, NETTLE -> "先躲开，落地后潜行踩芽";
            case UNDERTOW, RIPPLE -> "踩稳潜行借潮，或避开";
            case SURGE -> "进两格内或退七格外";
            case LANTERNS, PETALS, PARADE -> marked ? "你被锁定，躲墙后半秒" : "锁定者躲到墙后";
            case ORBIT -> "走中线，旧位将落十字";
            case FOLD -> "斜出，十字可反噬";
            default -> spell.shape.dodge;
        };
    }

    private void charge(RaidStrike spell, double x, double y, double z, boolean second, int now) {
        var target = session.runners.get(focus);
        if (target != null && target.encounters != null) target.encounters.target(enemy);
        follow = second;
        skillMotion =
                spell == enemy.finisher ? RaidMotion.Action.FINISHER : RaidMotion.Action.OPENING;
        windupStart = now;
        markX = x;
        markY = y;
        markZ = z;
        pressure = 0;
        gait.clear();
        mob.stopUsingItem();
        mob.setNoAi(true);
        float yaw = RaidStrike.yaw(x - mob.getX(), z - mob.getZ());
        mob.setYRot(yaw);
        mob.setYHeadRot(yaw);
        mob.setYBodyRot(yaw);
        cast = spell.aim(mob.getX(), mob.getY(), mob.getZ(), x, z);
        warning = RaidWarning.draw(session.engine.level, cast, projectionSlot);
        fireAt = (now + 4) / 5 * 5 + (second ? enemy.followTicks(angry) : enemy.windup());
        response.begin(enemy, spell, fireAt);
        mob.setCustomName(DisplayText.of(spell.title + " · 蓄力").withStyle(ChatFormatting.YELLOW));
        status();
        session.engine.level.playSound(
                null,
                mob.blockPosition(),
                RaidVoice.windup(enemy, skillMotion == RaidMotion.Action.FINISHER),
                SoundSource.HOSTILE,
                .8f,
                second ? 1.8f : enemy.boss() ? 1.35f : 1.65f);
        for (var member : session.runners.values()) {
            if (member.player.distanceToSqr(mob) <= 15 * 15 && mob.hasLineOfSight(member.player))
                session.message(
                        member,
                        spell.title + " · " + cue(spell, member.player.getUUID().equals(focus)));
        }
        outline(cast);
    }

    // One last input cue, only for a runner who is still in danger. The boss bar remains
    // readable when a player has turned their back, or is too close to see the overhead label.
    private void prompt() {
        for (var member : session.runners.values()) {
            var p = member.player;
            if (p.isAlive()
                    && cast.hits(p.getX(), p.getY(), p.getZ())
                    && !session.combat.hidden(p)
                    && mob.hasLineOfSight(p))
                session.message(member, cast.spell().title + " · " + response.type().action);
        }
    }

    private void status() {
        int ticks = fireAt - session.elapsed;
        String beat = ticks <= 10 ? "0.5 秒 · " : ticks <= 20 ? "1 秒 · " : "";
        if (health != null)
            health.setName(
                    DisplayText.of(
                            beat
                                    + (follow ? "追击 · " : angry ? "二阶段 · " : "")
                                    + cast.spell().title
                                    + " · "
                                    + cue(cast.spell(), false)
                                    + " · 打断 "
                                    + (int) pressure
                                    + "/"
                                    + threshold));
    }

    private boolean raisedShield() {
        return !closed
                && mob.isAlive()
                && RaidTactics.shield(
                        enemy,
                        cast != null,
                        fireAt - session.elapsed,
                        recoverUntil != 0 || dashLeft > 0);
    }

    boolean blocksArrow(ServerPlayer attacker, AbstractArrow arrow) {
        if (!raisedShield()) return false;
        var v = arrow.getDeltaMovement();
        if (!RaidTactics.shielded(mob.getYRot(), v.x, v.z, angry)) return false;
        if (session.elapsed >= cancelHint) {
            var member = session.runners.get(attacker.getUUID());
            if (member != null)
                session.message(
                        member,
                        enemy == RaidThreat.ICECLAW
                                ? "正面挡箭 · 绕侧后，或在合钳前最后半秒射中"
                                : "正面挡箭 · 绕到侧后，贴身近战或蓄力时射击");
            cancelHint = session.elapsed + 20;
        }
        return true;
    }

    void precisionHit(ServerPlayer player, boolean arrow) {
        if (arrow && raisedShield()) {
            counter(player.getUUID(), session.elapsed, 50, "侧击破盾");
        } else if (casting()) {
            if (arrow && enemy.habit == RaidThreat.Habit.SPOOL)
                counter(player.getUUID(), session.elapsed, 65, "丝轴断裂");
            if (!arrow
                    && enemy.habit == RaidThreat.Habit.LID
                    && player.onGround()
                    && player.isShiftKeyDown()
                    && player.distanceToSqr(mob) < 4)
                counter(player.getUUID(), session.elapsed, 65, "箱盖压住");
        }
    }

    boolean casting() {
        return !closed && cast != null && mob.isAlive();
    }

    void struck(float damage) {
        if (closed || !mob.isAlive() || !(damage > 0)) return;
        ornaments.struck();
        if (cast == null) return;
        pressure += damage;
        if (pressure >= threshold) interrupt();
        else status();
    }

    boolean interrupt() {
        if (closed || cast == null || !mob.isAlive()) return false;
        tactics.interrupted();
        recover(session.elapsed, 40, "施法打断");
        return true;
    }

    private void recover(int now, int duration, String reason) {
        gait.clear();
        recoveredAt = now;
        staggered = !"收招".equals(reason) && !"制动".equals(reason);
        clearCast();
        pursueUntil = 0;
        dashLeft = 0;
        recoverUntil = now + duration;
        next =
                Math.max(
                        now + enemy.cooldown() - (angry ? (enemy.boss() ? 20 : 40) : 0),
                        recoverUntil + 20);
        mob.setNoAi(true);
        mob.setCustomName(DisplayText.of(reason + " · 破绽").withStyle(ChatFormatting.AQUA));
        if (health != null) {
            String action = groundEffect != null ? groundCue() : "现在反击";
            health.setName(DisplayText.of(enemy.title + " · " + reason + " · " + action));
        }
    }

    private void release(int now) {
        var locked = cast;
        clearCast();
        var spell = locked.spell();
        ornaments.launch(skillMotion);
        int hits = impact(locked);
        if (closed || session.closed || !mob.isAlive()) return;
        if (RaidTactics.dashes(enemy, spell)) {
            dashCast = locked;
            dashMiss = hits == 0;
            dash = new Vec3(locked.forwardX() * .60, 0, locked.forwardZ() * .60);
            dashLeft = RaidTactics.dashLength(enemy, angry);
            String cue =
                    switch (enemy.habit) {
                        case SKATE -> "急滑 · 小心冰面";
                        case DIVE -> "俯冲 · 侧移";
                        case WHEEL -> "引撞石柱 · 未停将震地";
                        default -> "冲车 · 横移避开";
                    };
            mob.setCustomName(DisplayText.of(cue).withStyle(ChatFormatting.YELLOW));
            if (health != null) health.setName(DisplayText.of(enemy.title + " · " + cue));
            return;
        }
        residue(spell);
        if (RaidTactics.rebound(locked, hits, mob.getX(), mob.getY(), mob.getZ())) {
            if (enemy == RaidThreat.SNAP || enemy == RaidThreat.PALIMPSEST) {
                // Self-damage is nonlethal. A real player must land the finishing hit for credit.
                if (mob.getHealth() > 1) mob.setHealth(Math.max(1, mob.getHealth() - 5));
            }
            counter(focus, now, 65, "落印反噬");
            return;
        }
        if (reaction(locked, hits, now)) return;
        if (!follow && tactics.combo(enemy, spell, angry, pumps()) && chain(locked, now)) return;
        recover(now, enemy.recovery(spell, follow), "收招");
        if (spell == RaidStrike.LANTERNS && session.runners.containsKey(focus)) {
            pursueUntil = now + 120;
            if (angry || hits > 0) RaidCombat.effect(mob, MobEffects.SPEED, 90, angry ? 1 : 0);
            next = now + (angry ? 40 : 55);
        }
    }

    private void residue(RaidStrike spell) {
        switch (enemy.habit) {
            case ICE -> leaveMark(RaidRemnant.Kind.ICE, angry ? 180 : 140);
            case RIME -> leaveMark(RaidRemnant.Kind.ICE, 80);
            case SPROUT, NURSE -> {
                if (spell == enemy.opener)
                    leaveMark(RaidRemnant.Kind.SPROUT, enemy.boss() ? 110 : 90);
            }
            case ROOT -> leaveMark(RaidRemnant.Kind.BRIAR, 70);
            case POOL -> leaveMark(RaidRemnant.Kind.EMBER, 65);
            case KILN -> leaveMark(RaidRemnant.Kind.EMBER, (angry ? 105 : 85) - pumps() * 25);
            case BLOTTING -> {
                if (spell == enemy.opener) leaveMark(RaidRemnant.Kind.INK, angry ? 125 : 85);
            }
            default -> {}
        }
    }

    private boolean reaction(RaidStrike.Aim locked, int hits, int now) {
        var spell = locked.spell();
        if (spell == RaidStrike.DYNAMO_OPEN) polarity = answered;
        if (hits != 0) return false;
        var member = session.runners.get(focus);
        if (member == null) return false;
        var p = member.player;
        double distance = mob.distanceToSqr(p);
        if (distance > 16 * 16) return false;
        if (answered != null
                && (response.type() == RaidResponse.Challenge.TURN
                        || response.type() == RaidResponse.Challenge.STILL)) {
            // Already credited on the individual input. Don't record it again for the stumble.
            recover(now, 55, response.type() == RaidResponse.Challenge.TURN ? "断线" : "屏息");
            return true;
        }
        switch (enemy.habit) {
            case WICK, SURF -> {
                if (answered == null) return false;
                recover(now, 55, enemy.habit == RaidThreat.Habit.WICK ? "烛芯熄灭" : "浪头落空");
            }
            case TUSK -> {
                if (!locked.betweenHorns(p.getX(), p.getY(), p.getZ())
                        || !mob.hasLineOfSight(p)
                        || session.combat.hidden(p)) return false;
                counter(focus, now, 65, "双角卡住");
            }
            case BURROW -> counter(focus, now, 55, "出土扑空");
            case WINCH -> {
                if (angry && spell == enemy.opener) return false;
                if (spell == enemy.finisher && !follow) return false;
                counter(focus, now, 65, "吊索脱扣");
            }
            case SAND -> {
                if (spell != enemy.opener) return false;
                if (angry && chain(locked, now)) return true;
                counter(focus, now, 65, "尾针扎地");
            }
            case BREATH -> {
                if (spell != enemy.finisher
                        || !RaidTactics.closeBehind(
                                locked, mob.getX(), mob.getZ(), p.getX(), p.getZ())
                        || !mob.hasLineOfSight(p)) return false;
                counter(focus, now, 70, "风箱泄压");
            }
            case POLAR -> {
                if (spell != enemy.finisher || polarity == null) return false;
                var rider = session.runners.get(polarity);
                if (rider == null
                        || rider.player.distanceToSqr(mob) >= 4
                        || !mob.hasLineOfSight(rider.player)) return false;
                recover(now, 60, "磁极短接");
            }
            case BREAKER -> {
                if (spell != enemy.finisher || distance >= 9 || !mob.hasLineOfSight(p))
                    return false;
                counter(focus, now, 55, "城壳开裂");
            }
            case DRUM -> {
                if (spell != enemy.finisher || answered == null) return false;
                recover(now, 55, "鼓面崩裂");
            }
            case MIRAGE -> {
                if (spell != enemy.finisher) return false;
                counter(focus, now, 45, "纸影散去");
            }
            default -> {
                return false;
            }
        }
        return true;
    }

    /** Independent targeting for the return hit. Memory casts never swivel to a replacement. */
    private boolean chain(RaidStrike.Aim locked, int now) {
        if (closed || session.closed || !mob.isAlive()) return false;
        cycle = 0;
        var end = enemy.finisher;
        switch (RaidTactics.aimRule(enemy)) {
            case MEMORY -> charge(end, markX, markY, markZ, true, now);
            case TURN, LOCKED -> {
                boolean turn = enemy == RaidThreat.ASTROLABE;
                double dx = turn ? -locked.forwardZ() : locked.forwardX();
                double dz = turn ? locked.forwardX() : locked.forwardZ();
                charge(end, mob.getX() + dx * 4, mob.getY(), mob.getZ() + dz * 4, true, now);
            }
            case SELF ->
                    charge(
                            end,
                            mob.getX() + locked.forwardX(),
                            mob.getY(),
                            mob.getZ() + locked.forwardZ(),
                            true,
                            now);
            case TARGET -> {
                var victim = choose(end);
                if (victim == null) return false;
                focus = victim.getUUID();
                charge(end, victim.getX(), victim.getY(), victim.getZ(), true, now);
            }
        }
        return true;
    }

    private void leaveMark(RaidRemnant.Kind kind, int duration) {
        if (groundEffect != null) groundEffect.close();
        groundEffect = RaidRemnant.at(session, kind, duration, markX, markY, markZ, projectionSlot);
        if (groundEffect == null) return;
        for (var runner : session.runners.values())
            if (runner.player.distanceToSqr(mob) <= 225) session.message(runner, groundCue());
    }

    private void travel(int now) {
        double x = mob.getX(), z = mob.getZ();
        mob.move(MoverType.SELF, dash);
        boolean stopped = Math.hypot(mob.getX() - x, mob.getZ() - z) < .32;
        if (!stopped && --dashLeft > 0) return;
        dashLeft = 0;
        if (stopped) {
            counter(focus, now, 65, "撞停");
        } else if (enemy.habit == RaidThreat.Habit.DIVE && dashMiss) {
            counter(focus, now, 55, "俯冲落空");
        } else if (enemy == RaidThreat.SOLSTICE) {
            chain(dashCast, now);
        } else if (enemy == RaidThreat.AURORA) {
            leaveMark(RaidRemnant.Kind.ICE, angry ? 100 : 65);
            if (angry) chain(dashCast, now);
            else if (dashMiss) counter(focus, now, 55, "滑行急停");
            else recover(now, 25, "制动");
        } else recover(now, 25, "制动");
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
                null, mob.blockPosition(), RaidVoice.strike(enemy), SoundSource.HOSTILE, 1, .75f);
        int hits = 0;
        answered = null;
        // Damage may synchronously settle a player and close the entire field.
        for (var m : List.copyOf(session.runners.values())) {
            if (closed || session.closed || !mob.isAlive()) break;
            var p = m.player;
            if (!locked.hits(p.getX(), p.getY(), p.getZ())
                    || !mob.hasLineOfSight(p)
                    || session.combat.hidden(p)) continue;
            if (response.succeeds(
                    p.getUUID(),
                    p.onGround(),
                    p.isShiftKeyDown(),
                    p.getYRot(),
                    p.getX() - mob.getX(),
                    p.getZ() - mob.getZ(),
                    p.getY() - locked.y())) {
                if (answered == null || p.getUUID().equals(focus)) answered = p.getUUID();
                m.counters++;
                if (m.encounters != null) m.encounters.counter(enemy);
                String cue =
                        switch (response.type()) {
                            case RUN -> "疾跑熄灯";
                            case SURF -> {
                                if (RaidOutfit.anchored(m)) yield "压舱稳住 · 涌浪免伤";
                                p.push(0, .37, 0);
                                p.syncVelocity = true;
                                RaidCombat.effect(p, MobEffects.SLOW_FALLING, 30, 0);
                                yield "借浪缓降";
                            }
                            case HOP -> "跳过震波";
                            case TURN -> "转身断线";
                            case STILL -> "屏息成功";
                            case BRACE -> "蹲稳免伤";
                            case CURRENT -> {
                                if (!RaidOutfit.anchored(m)) RaidCombat.move(p, mob, -.92);
                                yield RaidOutfit.anchored(m) ? "压舱稳住 · 回流免伤" : "借潮免伤 · 贴近内圈或退远";
                            }
                            default -> throw new IllegalStateException();
                        };
                session.message(m, cue);
                continue;
            }
            if (m.outfit.smother(session, m, locked.spell()) || RaidOutfit.blocks(session, m, mob))
                continue;
            if (m.wardUntil > session.elapsed) {
                m.wardUntil = 0;
                session.message(m, "护身纸符抵消了" + locked.spell().title);
                continue;
            }
            if (m.encounters != null) m.encounters.expose(enemy);
            if (!p.hurtServer(level, mob.damageSources().mobAttack(mob), locked.spell().damage)
                    || session.engine.active(p) != session) continue;
            hits++;
            switch (locked.spell().effect) {
                case PUSH -> {
                    if (!RaidOutfit.anchored(m)) RaidCombat.move(p, mob, 1.15);
                }
                case PULL -> {
                    if (!RaidOutfit.anchored(m)) RaidCombat.move(p, mob, -.92);
                }
                case CHILL -> RaidCombat.effect(p, MobEffects.SLOWNESS, 55, 2);
                case BURN -> {
                    if (enemy != RaidThreat.CASTER || pumps() == 0) p.igniteForSeconds(3);
                }
                case ROOT -> RaidCombat.effect(p, MobEffects.SLOWNESS, 30, 5);
                case WEAK -> RaidCombat.effect(p, MobEffects.WEAKNESS, 75, 0);
                case MARK -> RaidCombat.effect(p, MobEffects.GLOWING, 100, 0);
                case VENOM -> RaidCombat.effect(p, MobEffects.POISON, 55, 0);
                case LIFT -> {
                    if (!RaidOutfit.anchored(m)) {
                        p.push(0, .46, 0);
                        p.syncVelocity = true;
                    }
                }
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
        gait.clear();
        clearCast();
        if (groundEffect != null) groundEffect.close();
        groundEffect = null;
        if (health != null) health.removeAllPlayers();
        ornaments.close();
    }
}
