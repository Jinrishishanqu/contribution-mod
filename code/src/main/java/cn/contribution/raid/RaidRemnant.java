package cn.contribution.raid;

import cn.contribution.raid.world.RaidGround;
import cn.contribution.text.DisplayText;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.Brightness;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.UUID;

/**
 * One bounded projection per caster, shared by ice, sprouts, ash, ink or thorns. No block edits.
 */
final class RaidRemnant implements AutoCloseable {
    enum Kind {
        ICE,
        SPROUT,
        BRIAR,
        EMBER,
        INK
    }

    enum Result {
        WAIT,
        EXPIRED,
        FROZEN,
        TRAMPLED,
        BLOOM
    }

    private final RaidStrike.Aim area;
    private final Kind kind;
    private int pulseAt;
    private final int until;
    private final Display.ItemDisplay display;
    private boolean outside;
    private int stood;
    private UUID presser;

    private RaidRemnant(
            RaidStrike.Aim area, Kind kind, int until, Display.ItemDisplay display, int start) {
        this.area = area;
        this.kind = kind;
        this.pulseAt = start + 20;
        this.until = until;
        this.display = display;
    }

    static RaidRemnant at(
            RaidSession game,
            Kind kind,
            int duration,
            double x,
            double y,
            double z,
            int projectionSlot) {
        var level = game.engine.level;
        var foot = BlockPos.containing(x, y + .05, z);
        // Project to a floor, not to the jump height captured when a spell first locked.
        for (int i = 0; i < 3 && level.getBlockState(foot.below()).isAir(); i++)
            foot = foot.below();
        if (foot.getY() <= RaidGround.FLOOR
                || level.getBlockState(foot.below()).isAir()
                || !level.getBlockState(foot).getCollisionShape(level, foot).isEmpty()) return null;
        var area = RaidStrike.SLEET.aim(x, foot.getY(), z, x, z);
        Display.ItemDisplay marker;
        if (kind != Kind.SPROUT) marker = RaidWarning.remnant(level, area, kind, projectionSlot);
        else {
            marker = new Display.ItemDisplay(EntityTypes.ITEM_DISPLAY, level);
            marker.setItemStack(new ItemStack(Items.FLOWERING_AZALEA));
            marker.setItemTransform(ItemDisplayContext.NONE);
            marker.setNoGravity(true);
            marker.snapTo(x, foot.getY() + .5, z, 0, 0);
            marker.setCustomName(DisplayText.of("潜行压芽").withStyle(ChatFormatting.GREEN));
            marker.setCustomNameVisible(true);
            marker.setBrightnessOverride(Brightness.FULL_BRIGHT);
            marker.setViewRange(.6f);
            marker.addTag(RaidGround.TAG);
            marker.addTag("contribution.raid.sprout");
            if (!level.addFreshEntity(marker)) {
                marker.discard();
                return null;
            }
        }
        return marker == null
                ? null
                : new RaidRemnant(area, kind, game.elapsed + duration, marker, game.elapsed);
    }

    UUID presser() {
        return presser;
    }

    Result tick(RaidSession game, Mob owner, boolean captain) {
        int now = game.elapsed;
        if (display.isRemoved()) return Result.EXPIRED;
        if (kind != Kind.ICE && kind != Kind.SPROUT) return pulse(game, owner, now);
        if (kind == Kind.ICE) {
            if (now >= until) return Result.EXPIRED;
            boolean inside = area.hits(owner.getX(), owner.getY(), owner.getZ());
            if (!inside) outside = true;
            // An ice patch dropped under the foe must first be vacated. No free stun lock.
            else if (captain && outside) return Result.FROZEN;
            if (now % 20 == 0) {
                area.outline(
                        (x, y, z) ->
                                game.engine.level.sendParticles(
                                        ParticleTypes.SNOWFLAKE, x, y, z, 2, .04, .08, .04, .02));
                for (var runner : game.runners.values()) {
                    var p = runner.player;
                    if (area.hits(p.getX(), p.getY(), p.getZ())
                            && owner.hasLineOfSight(p)
                            && !game.combat.hidden(p))
                        RaidCombat.effect(p, MobEffects.SLOWNESS, 25, 1);
                }
            }
            return Result.WAIT;
        }
        if (now >= until) return Result.BLOOM;
        if (now % 10 == 0)
            game.engine.level.sendParticles(
                    ParticleTypes.HAPPY_VILLAGER,
                    area.x(),
                    area.y() + .6,
                    area.z(),
                    6,
                    .38,
                    .42,
                    .38,
                    .02);
        UUID first = null;
        for (var runner : game.runners.values()) {
            var p = runner.player;
            if (!p.onGround()
                    || !p.isShiftKeyDown()
                    || Math.abs(p.getY() - area.y()) > .65
                    || p.distanceToSqr(area.x(), area.y(), area.z()) > 2.25) continue;
            var ray =
                    new ClipContext(
                            p.getEyePosition(),
                            new Vec3(area.x(), area.y() + .35, area.z()),
                            ClipContext.Block.COLLIDER,
                            ClipContext.Fluid.NONE,
                            p);
            if (game.engine.level.clip(ray).getType() != HitResult.Type.MISS) continue;
            if (p.getUUID().equals(presser))
                return now - stood >= 15 ? Result.TRAMPLED : Result.WAIT;
            if (first == null) first = p.getUUID();
        }
        presser = first;
        stood = now;
        return Result.WAIT;
    }

    private Result pulse(RaidSession game, Mob owner, int now) {
        if (now >= until) return Result.EXPIRED;
        if (now < pulseAt) return Result.WAIT;
        pulseAt = now + 25;
        var particle =
                switch (kind) {
                    case BRIAR -> ParticleTypes.HAPPY_VILLAGER;
                    case INK -> ParticleTypes.WITCH;
                    default -> ParticleTypes.SMALL_FLAME;
                };
        game.engine.level.sendParticles(
                particle, area.x(), area.y() + .2, area.z(), 9, 1.18, .08, 1.18, .01);
        for (var runner : List.copyOf(game.runners.values())) {
            if (game.closed || display.isRemoved() || !owner.isAlive()) return Result.EXPIRED;
            var p = runner.player;
            if (!p.onGround()
                    || !area.hits(p.getX(), p.getY(), p.getZ())
                    || !owner.hasLineOfSight(p)
                    || game.combat.hidden(p)) continue;
            if (kind == Kind.BRIAR) RaidCombat.effect(p, MobEffects.SLOWNESS, 26, 2);
            else if (kind == Kind.INK) RaidCombat.effect(p, MobEffects.WEAKNESS, 35, 0);
            else if (!runner.outfit.smother(game, runner, RaidStrike.CRUCIBLE_RETURN)
                    && !RaidOutfit.blocks(game, runner, owner)) {
                if (p.hurtServer(game.engine.level, owner.damageSources().mobAttack(owner), 2)
                        && !game.closed
                        && game.engine.active(p) == game) p.igniteForSeconds(1);
            }
        }
        return Result.WAIT;
    }

    @Override
    public void close() {
        display.discard();
    }
}
