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
        net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents.BEFORE.register(
                (level, player, pos, state, entity) -> {
                    var engine = RaidEngine.current();
                    if (engine == null || !(player instanceof ServerPlayer p)) return true;
                    var run = engine.active(p);
                    if (run != null) run.fieldworks.mine(p, pos);
                    return false;
                });
        UseBlockCallback.EVENT.register(
                (user, level, hand, hit) -> {
                    var engine = RaidEngine.current();
                    if (engine == null || !(user instanceof ServerPlayer player))
                        return InteractionResult.PASS;
                    // A secondary-hand packet must not open a second, unmanaged vanilla
                    // menu for the very same barrel.
                    if (hand == InteractionHand.MAIN_HAND) {
                        var game = engine.active(player);
                        if (game == null || !game.fieldworks.install(player, hit))
                            engine.block(player, hit.getBlockPos());
                    }
                    return InteractionResult.SUCCESS_SERVER;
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
                    var match = engine.active(player);
                    if (match != null
                            && match.live
                            && hand == InteractionHand.MAIN_HAND
                            && entity.entityTags().contains(RaidGuards.TAG)
                            && player.isWithinEntityInteractionRange(entity, .25)
                            && player.hasLineOfSight(entity)
                            && match.item(player, hand)) return InteractionResult.SUCCESS_SERVER;
                    return InteractionResult.FAIL;
                });
        ServerLivingEntityEvents.ALLOW_DAMAGE.register(
                (entity, source, damage) -> {
                    var game = RaidEngine.current();
                    if (game == null) return true;
                    if (entity instanceof ServerPlayer target) {
                        var session = game.active(target);
                        if (session == null || !session.live) return false;
                        var m = session.runners.get(target.getUUID());
                        if (m == null) return false;
                        if (source.getDirectEntity() instanceof AbstractArrow
                                && m.deflectUntil > session.elapsed) return false;
                        if (source.getEntity() != null
                                && session.combat.muted(source.getEntity().getUUID())) return false;
                        if (source.getEntity() instanceof net.minecraft.world.entity.Mob mob) {
                            if (session.combat.hidden(target) || session.powers.frozen(mob))
                                return false;
                            return !RaidOutfit.blocks(session, m, mob) && !session.powers.guard(m);
                        }
                        if (source.getEntity() instanceof ServerPlayer other) {
                            return other != target
                                    && session.run.contested()
                                    && game.active(other) == session
                                    && !session.powers.guard(m);
                        }
                        return true;
                    }
                    if (entity.entityTags().contains(RaidGuards.TAG)
                            && source.getEntity() instanceof net.minecraft.world.entity.Mob)
                        return false;
                    if (source.getEntity() instanceof ServerPlayer player) {
                        var session = game.active(player);
                        return session != null
                                && !session.combat.muted(player.getUUID())
                                && session.live
                                && entity.entityTags().contains(RaidGuards.TAG)
                                && session.guards.accepts(entity, player, source.getDirectEntity());
                    }
                    return true;
                });
        ServerLivingEntityEvents.AFTER_DAMAGE.register(
                (victim, source, base, amount, blocked) -> {
                    var engine = RaidEngine.current();
                    if (engine == null || blocked || amount <= 0) return;
                    if (victim instanceof ServerPlayer target) {
                        var run = engine.active(target);
                        if (run != null && run.live) {
                            var member = run.runners.get(target.getUUID());
                            if (member != null)
                                member.outfit.hurt(
                                        run,
                                        member,
                                        source.getEntity()
                                                        instanceof
                                                        net.minecraft.world.entity.LivingEntity e
                                                ? e
                                                : null);
                        }
                    }
                    if (source.getEntity() instanceof ServerPlayer player) {
                        var session = engine.active(player);
                        if (session != null) {
                            if (source.getDirectEntity() instanceof AbstractArrow)
                                session.guards.precisionHit(victim, player, true);
                            else if (source.getDirectEntity() == player
                                    && player.isShiftKeyDown()
                                    && source.is(
                                            net.minecraft.world.damagesource.DamageTypes
                                                    .PLAYER_ATTACK))
                                session.guards.precisionHit(victim, player, false);
                            session.combat.impact(player, victim, source, amount);
                            session.guards.pressure(victim, amount);
                        }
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
                    if (engine == null || !entity.entityTags().contains(RaidGuards.TAG)) return;
                    var attacker =
                            source.getEntity() instanceof ServerPlayer direct
                                    ? direct
                                    : entity.getKillCredit();
                    if (attacker instanceof ServerPlayer player) {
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
