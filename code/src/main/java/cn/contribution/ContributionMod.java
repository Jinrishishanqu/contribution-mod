package cn.contribution;

import cn.contribution.command.ContributionCommands;
import cn.contribution.industry.CompletedCombat;
import cn.contribution.industry.IndustryMatcher;
import cn.contribution.industry.IndustryRegistry;
import cn.contribution.runtime.ContributionRuntime;
import cn.contribution.runtime.PlayerSessions;
import cn.contribution.shop.ShopSnapshotPayload;
import cn.contribution.stock.StockSnapshotPayload;
import cn.contribution.telemetry.ServerSamples;
import cn.contribution.ui.ContributionSnapshotPayload;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerEntityCombatEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.server.level.ServerPlayer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class ContributionMod implements ModInitializer {
    public static final String MOD_ID = "contribution";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    @Override
    public void onInitialize() {
        cn.contribution.raid.RaidHooks.register();
        cn.contribution.raid.RaidNetwork.register();
        cn.contribution.items.FunItems.initialize();
        PayloadTypeRegistry.clientboundPlay()
                .register(StockSnapshotPayload.TYPE, StockSnapshotPayload.CODEC);
        PayloadTypeRegistry.clientboundPlay()
                .register(
                        cn.contribution.stock.StockAnalysisPayload.TYPE,
                        cn.contribution.stock.StockAnalysisPayload.CODEC);
        PayloadTypeRegistry.clientboundPlay()
                .register(ShopSnapshotPayload.TYPE, ShopSnapshotPayload.CODEC);
        PayloadTypeRegistry.clientboundPlay()
                .register(ContributionSnapshotPayload.TYPE, ContributionSnapshotPayload.CODEC);
        PayloadTypeRegistry.clientboundPlay()
                .register(
                        cn.contribution.title.TitleLabelPayload.TYPE,
                        cn.contribution.title.TitleLabelPayload.CODEC);
        cn.contribution.network.VersionCompatibility.register();
        IndustryRegistry.bootstrap();
        ServerLifecycleEvents.SERVER_STARTED.register(
                cn.contribution.items.ItemResourcePack::export);
        ServerLifecycleEvents.SERVER_STARTED.register(ContributionRuntime::start);
        ServerLifecycleEvents.END_DATA_PACK_RELOAD.register(
                (server, resources, success) -> {
                    if (success && ContributionRuntime.statistics() != null)
                        cn.contribution.industry.RuleManager.stage(server);
                });
        ServerLifecycleEvents.SERVER_STOPPING.register(ContributionRuntime::stop);
        ServerTickEvents.START_SERVER_TICK.register(ServerSamples::beginTick);
        ServerTickEvents.END_SERVER_TICK.register(ContributionRuntime::tick);
        CommandRegistrationCallback.EVENT.register(
                (dispatcher, registry, selection) ->
                        ContributionCommands.register(dispatcher, registry));
        PlayerSessions.register();
        PlayerBlockBreakEvents.AFTER.register(
                (level, player, pos, state, entity) -> {
                    if (player instanceof ServerPlayer serverPlayer
                            && ContributionRuntime.statistics() != null) {
                        ContributionRuntime.statistics()
                                .block(serverPlayer, pos, state, IndustryMatcher.Action.MINE);
                    }
                });
        ServerEntityCombatEvents.AFTER_KILLED_OTHER_ENTITY.register(
                (level, killer, victim, damage) -> {
                    if (killer instanceof ServerPlayer player
                            && ContributionRuntime.statistics() != null) {
                        ContributionRuntime.statistics()
                                .gameEvent(
                                        level.getServer(), "contribution:entity/kill", 1, player);
                        CompletedCombat.killed(
                                ContributionRuntime.statistics(), player, victim, damage);
                    }
                });
        LOGGER.info(
                "Loaded {} built-in contribution industries", IndustryRegistry.builtIns().size());
    }
}
