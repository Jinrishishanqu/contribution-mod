package cn.contribution.runtime;

import cn.contribution.account.AccountIdentityService;
import cn.contribution.command.RequestLimiter;
import cn.contribution.event.EventCommands;
import cn.contribution.industry.CompletedCombat;
import cn.contribution.items.FunItems;
import cn.contribution.landmark.FacilityManualCommands;
import cn.contribution.landmark.FacilityWorkCommands;
import cn.contribution.landmark.LandmarkCommands;
import cn.contribution.mail.MailCommands;
import cn.contribution.raid.RaidEngine;
import cn.contribution.shop.ShopUiNetwork;
import cn.contribution.shop.SkinPreview;
import cn.contribution.stock.StockUiNetwork;
import cn.contribution.telemetry.Telemetry;
import cn.contribution.ui.ContributionDialogs;
import cn.contribution.ui.ContributionSnapshotPayload;
import cn.contribution.ui.MarketDialogs;
import cn.contribution.ui.TaskDialogs;

import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

/** Per-connection caches must also be reset when a single-player world stops. */
public final class PlayerSessions {
    private PlayerSessions() {}

    private record Cleanup(Consumer<UUID> forget, Runnable clear) {}

    private static final List<Cleanup> CACHES =
            List.of(
                    new Cleanup(CompletedCombat::forget, CompletedCombat::clear),
                    new Cleanup(RequestLimiter::forget, RequestLimiter::clear),
                    new Cleanup(ContributionDialogs::forget, ContributionDialogs::clear),
                    new Cleanup(TaskDialogs::forget, TaskDialogs::clear),
                    new Cleanup(MarketDialogs::forget, MarketDialogs::clear),
                    new Cleanup(LandmarkCommands::forget, LandmarkCommands::clear),
                    new Cleanup(FacilityManualCommands::forget, FacilityManualCommands::clear),
                    new Cleanup(FacilityWorkCommands::forget, FacilityWorkCommands::clear),
                    new Cleanup(FunItems::forget, FunItems::clear),
                    new Cleanup(StockUiNetwork::forget, StockUiNetwork::clear),
                    new Cleanup(MailCommands::forget, MailCommands::clear),
                    new Cleanup(EventCommands::forget, EventCommands::clear),
                    new Cleanup(SkinPreview::forget, SkinPreview::clear),
                    new Cleanup(ShopUiNetwork::forget, ShopUiNetwork::clear));

    public static void register() {
        ServerPlayConnectionEvents.JOIN.register(
                (handler, sender, server) -> joined(server, handler.player));
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> left(handler.player));
    }

    private static void joined(MinecraftServer server, ServerPlayer player) {
        if (RaidEngine.current() != null) RaidEngine.current().joined(player);
        var stocks = ContributionRuntime.stocks();
        if (stocks != null) stocks.invalidateOnlinePlayers();
        if (AccountIdentityService.isBotName(player.getGameProfile().name())) return;
        var checkins = ContributionRuntime.checkins();
        if (checkins != null) checkins.joined(player.getUUID());
        if (Telemetry.enabled())
            Telemetry.event(
                    "join",
                    player.getUUID(),
                    "custom_ui",
                    ServerPlayNetworking.canSend(player, ContributionSnapshotPayload.TYPE));
        ContributionRuntime.registerOnlinePlayer(server, player);
    }

    private static void left(ServerPlayer player) {
        if (RaidEngine.current() != null) RaidEngine.current().left(player);
        ContributionRuntime.disconnectPlayer(player);
        var id = player.getUUID();
        if (Telemetry.enabled()
                && !AccountIdentityService.isBotName(player.getGameProfile().name()))
            Telemetry.event("leave", id);
        var stocks = ContributionRuntime.stocks();
        if (stocks != null) stocks.invalidateOnlinePlayers();
        var checkins = ContributionRuntime.checkins();
        if (checkins != null) checkins.left(id);
        forget(id);
    }

    static void forget(UUID id) {
        for (var cache : CACHES) cache.forget.accept(id);
    }

    static void clear() {
        for (var cache : CACHES) cache.clear.run();
    }
}
