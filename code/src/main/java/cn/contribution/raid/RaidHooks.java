package cn.contribution.raid;

import cn.contribution.raid.RaidRun.Outcome;
import cn.contribution.raid.RaidRun.Report;

import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;

public final class RaidHooks {
    private RaidHooks() {}

    public static void register() {
        UseBlockCallback.EVENT.register(
                (user, level, hand, hit) -> {
                    var engine = RaidEngine.current();
                    if (engine == null || !(user instanceof ServerPlayer player))
                        return InteractionResult.PASS;
                    if (hand == InteractionHand.MAIN_HAND
                            && engine.block(player, hit.getBlockPos()))
                        return InteractionResult.SUCCESS_SERVER;
                    return engine.item(player, hand)
                            ? InteractionResult.SUCCESS_SERVER
                            : InteractionResult.PASS;
                });
        UseItemCallback.EVENT.register(
                (user, level, hand) -> {
                    var engine = RaidEngine.current();
                    if (engine != null
                            && user instanceof ServerPlayer player
                            && engine.item(player, hand)) return InteractionResult.SUCCESS_SERVER;
                    return InteractionResult.PASS;
                });
        UseEntityCallback.EVENT.register(
                (user, level, hand, entity, hit) -> {
                    var engine = RaidEngine.current();
                    if (engine == null || !(user instanceof ServerPlayer player))
                        return InteractionResult.PASS;
                    var desk = engine.hub.keeper(entity);
                    if (desk != null
                            && hand == InteractionHand.MAIN_HAND
                            && engine.active(player) == null
                            && player.isWithinEntityInteractionRange(entity, .25)
                            && player.hasLineOfSight(entity)) {
                        engine.console.desk(player, desk);
                        return InteractionResult.SUCCESS_SERVER;
                    }
                    return InteractionResult.FAIL;
                });
        ServerLivingEntityEvents.ALLOW_DAMAGE.register(
                (entity, source, damage) -> {
                    var game = RaidEngine.current();
                    if (game == null) return true;
                    if (entity instanceof ServerPlayer target) {
                        var session = game.active(target);
                        if (session == null || !session.live) return false;
                        if (source.getEntity() != null
                                && session.combat.muted(source.getEntity().getUUID())) return false;
                        if (source.getEntity() instanceof net.minecraft.world.entity.Mob
                                && session.combat.hidden(target)) return false;
                        if (source.getEntity() instanceof ServerPlayer other) {
                            return other != target
                                    && session.run.contested()
                                    && game.active(other) == session;
                        }
                        return true;
                    }
                    if (source.getEntity() instanceof ServerPlayer player) {
                        var session = game.active(player);
                        return session != null
                                && !session.combat.muted(player.getUUID())
                                && session.live
                                && entity.entityTags().contains(RaidGuards.TAG);
                    }
                    return true;
                });
        ServerLivingEntityEvents.AFTER_DAMAGE.register(
                (victim, source, base, amount, blocked) -> {
                    var engine = RaidEngine.current();
                    if (engine != null
                            && !blocked
                            && source.getEntity() instanceof ServerPlayer player) {
                        var session = engine.active(player);
                        if (session != null) session.combat.impact(player, victim, source, amount);
                    }
                });
        ServerLivingEntityEvents.ALLOW_DEATH.register(
                (entity, source, damage) -> {
                    var engine = RaidEngine.current();
                    if (engine == null || !(entity instanceof ServerPlayer player)) return true;
                    player.setHealth(player.getMaxHealth());
                    var session = engine.active(player);
                    if (session != null)
                        session.end(
                                player.getUUID(), Report.lost(Outcome.DEAD, "阵亡 · 携行物资与带入配装遗失"));
                    return false;
                });
        ServerLivingEntityEvents.AFTER_DEATH.register(
                (entity, source) -> {
                    var engine = RaidEngine.current();
                    if (engine != null && source.getEntity() instanceof ServerPlayer player) {
                        var session = engine.active(player);
                        if (session != null) session.killed(player, entity);
                    }
                });
        ServerEntityEvents.ENTITY_LOAD.register(
                (entity, level) -> {
                    if (RaidEngine.current() != null && entity instanceof AbstractArrow arrow) {
                        arrow.pickup = AbstractArrow.Pickup.DISALLOWED;
                    }
                });
    }
}
