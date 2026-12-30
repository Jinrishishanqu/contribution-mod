package cn.contribution.stock;

import cn.contribution.runtime.ContributionRuntime;
import cn.contribution.ui.StockDialogs;
import cn.contribution.ui.UiPage;

import com.google.gson.Gson;

import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/** Detects the optional client receiver; vanilla clients keep native dialogs. */
public final class StockUiNetwork {
    private static final Gson JSON = new Gson();
    private static final AtomicLong CLOCK_REVISION = new AtomicLong();

    static long nextClockRevision() {
        return CLOCK_REVISION.incrementAndGet();
    }

    private static final Set<UUID> FORCE_VANILLA = ConcurrentHashMap.newKeySet();

    private StockUiNetwork() {}

    public static void openDefault(CommandSourceStack source) {
        if (source.getPlayer() != null) FORCE_VANILLA.remove(source.getPlayer().getUUID());
        market(source);
    }

    public static void openVanilla(CommandSourceStack source) {
        ServerPlayer player = source.getPlayer();
        if (player == null) {
            source.sendFailure(Component.literal("请在游戏内打开股票市场"));
            return;
        }
        useVanilla(player.getUUID());
        StockDialogs.market(source, 0, "name", "all");
    }

    public static void forget(UUID player) {
        FORCE_VANILLA.remove(player);
        CURRENT.remove(player);
        StockDialogs.forget(player);
    }

    public static void clear() {
        FORCE_VANILLA.clear();
        CURRENT.clear();
        StockDialogs.clear();
    }

    public static boolean clientUi(ServerPlayer player) {
        return !FORCE_VANILLA.contains(player.getUUID())
                && ServerPlayNetworking.canSend(player, StockSnapshotPayload.TYPE);
    }

    public static boolean analysisUi(ServerPlayer player) {
        return player != null
                && clientUi(player)
                && ServerPlayNetworking.canSend(player, StockAnalysisPayload.TYPE);
    }

    public static int analysis(
            CommandSourceStack source,
            java.util.function.Supplier<
                            java.util.concurrent.CompletableFuture<StockAnalysisPayload.View>>
                    request) {
        var player = source.getPlayer();
        if (!analysisUi(player)) return 0;
        if (!cn.contribution.command.RequestLimiter.allow(source)) {
            source.sendFailure(Component.literal("操作过快，请稍候"));
            return 0;
        }
        long revision = begin(player);
        request.get()
                .thenApply(StockAnalysisPayload.View::packet)
                .whenComplete(
                        (data, failure) ->
                                source.getServer()
                                        .execute(
                                                () -> {
                                                    if (!current(player, revision)
                                                            || !analysisUi(player)) return;
                                                    if (failure != null) {
                                                        source.sendFailure(
                                                                Component.literal("行情分析暂不可用，请刷新"));
                                                        return;
                                                    }
                                                    ServerPlayNetworking.send(player, data);
                                                    var page = UiPage.stock("analysis");
                                                    if (page != null)
                                                        page.sent(player.getUUID(), true);
                                                }));
        return 1;
    }

    private static final java.util.Map<UUID, Long> CURRENT = new ConcurrentHashMap<>();

    public static void useVanilla(UUID id) {
        CURRENT.remove(id);
        FORCE_VANILLA.add(id);
    }

    private static long begin(ServerPlayer player) {
        StockDialogs.forget(player.getUUID());
        long revision = nextClockRevision();
        CURRENT.put(player.getUUID(), revision);
        return revision;
    }

    private static boolean current(ServerPlayer player, long revision) {
        return !player.hasDisconnected()
                && CURRENT.getOrDefault(player.getUUID(), 0L) == revision
                && clientUi(player);
    }

    public static void market(CommandSourceStack source) {
        dashboard(source, false);
    }

    public static void portfolio(CommandSourceStack source) {
        dashboard(source, true);
    }

    private static void dashboard(CommandSourceStack source, boolean portfolio) {
        var player = source.getPlayer();
        if (player == null) {
            source.sendFailure(Component.literal("请在游戏内查看股票"));
            return;
        }
        if (!clientUi(player)) {
            if (portfolio) StockDialogs.portfolio(source);
            else StockDialogs.market(source, 0, "name", "all");
            return;
        }
        var service = ContributionRuntime.stocks();
        if (service == null) {
            source.sendFailure(Component.literal("股票市场尚未启动"));
            return;
        }
        long revision = begin(player);
        String view = portfolio ? "profile" : "market";
        service.dashboard(player.getUUID())
                .thenApply(
                        data -> {
                            var market = data.market();
                            return packet(
                                    new Snapshot(
                                            view,
                                            data,
                                            null,
                                            market.clockFresh() ? market.clockDay() : -1,
                                            market.clockFresh() ? market.clockTime() : -1,
                                            data.news(),
                                            revision));
                        })
                .whenComplete(
                        (payload, failure) ->
                                source.getServer()
                                        .execute(
                                                () -> {
                                                    if (!current(player, revision)) return;
                                                    if (failure != null)
                                                        source.sendFailure(
                                                                Component.literal("股票数据暂时不可用"));
                                                    else if (payload.fits())
                                                        send(player, view, payload);
                                                    else if (portfolio)
                                                        StockDialogs.portfolio(source);
                                                    else
                                                        StockDialogs.market(
                                                                source, 0, "name", "all");
                                                }));
    }

    public static void detail(CommandSourceStack source, String symbol, int days) {
        var player = source.getPlayer();
        if (player == null) {
            source.sendFailure(Component.literal("请在游戏内查看股票"));
            return;
        }
        if (!clientUi(player)) {
            StockDialogs.detail(source, symbol, days);
            return;
        }
        var service = ContributionRuntime.stocks();
        if (service == null) {
            source.sendFailure(Component.literal("股票市场尚未启动"));
            return;
        }
        long revision = begin(player);
        service.detail(player.getUUID(), symbol, days)
                .thenApply(
                        data ->
                                data == null
                                        ? null
                                        : packet(
                                                new Snapshot(
                                                        "detail", null, data, -1, -1, null,
                                                        revision)))
                .whenComplete(
                        (payload, failure) ->
                                source.getServer()
                                        .execute(
                                                () -> {
                                                    if (!current(player, revision)) return;
                                                    if (failure != null || payload == null) {
                                                        source.sendFailure(
                                                                Component.literal(
                                                                        failure == null
                                                                                ? "未找到这支股票"
                                                                                : "股票详情暂时不可用"));
                                                    } else if (payload.fits())
                                                        send(player, "detail", payload);
                                                    else StockDialogs.detail(source, symbol, days);
                                                }));
    }

    private static StockSnapshotPayload packet(Snapshot snapshot) {
        return new StockSnapshotPayload(JSON.toJson(snapshot));
    }

    private static void send(ServerPlayer player, String view, StockSnapshotPayload payload) {
        ServerPlayNetworking.send(player, payload);
        var page = UiPage.stock(view);
        if (page != null) page.sent(player.getUUID(), true);
    }

    public record Receipt(long tag, boolean success, String message) {}

    public static void receipt(ServerPlayer player, Receipt receipt) {
        if (player.hasDisconnected() || !clientUi(player)) return;
        var payload = packet(new Snapshot("receipt", null, null, -1, -1, null, 0, receipt));
        if (!payload.fits()) {
            // Preserve both the order identity and its outcome even with an oversized message.
            var compact =
                    new Receipt(
                            receipt.tag(),
                            receipt.success(),
                            receipt.success() ? "交易已完成，请刷新查看持仓" : "交易未完成，请刷新查看持仓");
            payload = packet(new Snapshot("receipt", null, null, -1, -1, null, 0, compact));
        }
        send(player, "receipt", payload);
    }

    public static void clock(
            ServerPlayer player, long day, int time, java.util.List<StockView.News> news) {
        clock(player, day, time, news, nextClockRevision());
    }

    static void clock(
            ServerPlayer player,
            long day,
            int time,
            java.util.List<StockView.News> news,
            long revision) {
        if (clientUi(player))
            ServerPlayNetworking.send(player, clockPayload(day, time, news, revision));
    }

    static void broadcastClock(
            java.util.List<ServerPlayer> players,
            long day,
            int time,
            java.util.List<StockView.News> news,
            long revision) {
        StockSnapshotPayload payload = null;
        for (ServerPlayer player : players) {
            if (!clientUi(player)) continue;
            if (payload == null) payload = clockPayload(day, time, news, revision);
            ServerPlayNetworking.send(player, payload);
        }
    }

    static StockSnapshotPayload clockPayload(
            long day, int time, java.util.List<StockView.News> news, long revision) {
        var payload = packet(new Snapshot("clock", null, null, day, time, news, revision));
        return payload.fits()
                ? payload
                : packet(
                        new Snapshot(
                                "clock", null, null, day, time, java.util.List.of(), revision));
    }

    public record Snapshot(
            String view,
            StockView.Dashboard dashboard,
            StockView.Detail detail,
            long day,
            int time,
            java.util.List<StockView.News> news,
            long clockRevision,
            Receipt receipt) {
        public Snapshot(
                String view,
                StockView.Dashboard dashboard,
                StockView.Detail detail,
                long day,
                int time,
                java.util.List<StockView.News> news,
                long clockRevision) {
            this(view, dashboard, detail, day, time, news, clockRevision, null);
        }

        public Snapshot(
                String view,
                StockView.Dashboard dashboard,
                StockView.Detail detail,
                long day,
                int time,
                java.util.List<StockView.News> news) {
            this(view, dashboard, detail, day, time, news, 0);
        }
    }
}
