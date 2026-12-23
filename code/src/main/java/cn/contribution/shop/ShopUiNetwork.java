package cn.contribution.shop;

import cn.contribution.api.AccountTarget;
import cn.contribution.runtime.ContributionRuntime;
import cn.contribution.ui.ShopDialogs;
import cn.contribution.ui.ShopRequests;
import cn.contribution.ui.UiPage;

import com.google.gson.Gson;

import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Keeps a player's catalog and management navigation in the selected UI mode. */
public final class ShopUiNetwork {
    private static final Gson JSON =
            new com.google.gson.GsonBuilder().disableHtmlEscaping().create();
    private static final Set<UUID> VANILLA = ConcurrentHashMap.newKeySet();
    private static final ShopRequests REQUESTS = new ShopRequests();

    private ShopUiNetwork() {}

    public record Snapshot(
            String view,
            int balance,
            List<ShopOffer> offers,
            boolean admin,
            ShopOffer editing,
            String message) {}

    public static boolean admin(CommandSourceStack source) {
        return Commands.hasPermission(Commands.LEVEL_ADMINS).test(source);
    }

    public static boolean clientUi(ServerPlayer player) {
        return !VANILLA.contains(player.getUUID())
                && ServerPlayNetworking.canSend(player, ShopSnapshotPayload.TYPE);
    }

    public static void forget(UUID player) {
        VANILLA.remove(player);
        REQUESTS.forget(player);
    }

    public static void clear() {
        VANILLA.clear();
        REQUESTS.clear();
    }

    public static void openDefault(CommandSourceStack source) {
        if (source.getPlayer() != null) VANILLA.remove(source.getPlayer().getUUID());
        open(source);
    }

    public static void openVanilla(CommandSourceStack source) {
        if (source.getPlayer() != null) VANILLA.add(source.getPlayer().getUUID());
        open(source);
    }

    public static void open(CommandSourceStack source) {
        catalog(source, "catalog");
    }

    public static void refresh(CommandSourceStack source) {
        catalog(source, "catalog_refresh");
    }

    public static void back(CommandSourceStack source) {
        catalog(source, "catalog_return");
    }

    public static void feedback(CommandSourceStack source, String message) {
        if (source.getPlayer() != null
                && !source.getPlayer().hasDisconnected()
                && clientUi(source.getPlayer()))
            send(source, new Snapshot("notice", -1, List.of(), admin(source), null, message));
    }

    private static void catalog(CommandSourceStack source, String view) {
        var player = source.getPlayer();
        if (!ready(source)) return;
        if (!clientUi(player)) {
            ShopDialogs.page(source, view.equals("catalog") ? 0 : -1);
            return;
        }
        long request = request(player);
        ContributionRuntime.shop()
                .offers(player.getUUID())
                .thenCombine(
                        ContributionRuntime.accounts()
                                .account(AccountTarget.byUuid(player.getUUID())),
                        (offers, account) ->
                                new Snapshot(
                                        view,
                                        account.map(value -> value.balance()).orElse(-1),
                                        offers,
                                        admin(source),
                                        null,
                                        ""))
                .whenComplete(
                        (snapshot, error) ->
                                source.getServer()
                                        .execute(
                                                () -> {
                                                    if (!current(player, request)) return;
                                                    if (error != null || snapshot.balance() < 0)
                                                        failure(source);
                                                    else send(source, snapshot);
                                                }));
    }

    public static void management(CommandSourceStack source) {
        management(source, "");
    }

    public static void management(CommandSourceStack source, String message) {
        if (!ready(source) || !admin(source)) return;
        if (!clientUi(source.getPlayer())) {
            ShopDialogs.management(source, -1, message);
            return;
        }
        var player = source.getPlayer();
        long request = request(player);
        ContributionRuntime.shop()
                .offers(true)
                .whenComplete(
                        (offers, error) ->
                                source.getServer()
                                        .execute(
                                                () -> {
                                                    if (!current(player, request)) return;
                                                    if (error != null) failure(source);
                                                    else
                                                        send(
                                                                source,
                                                                new Snapshot(
                                                                        "admin", -1, offers, true,
                                                                        null, message));
                                                }));
    }

    public static void edit(CommandSourceStack source, long id, String message) {
        if (!ready(source) || !admin(source)) return;
        var player = source.getPlayer();
        long request = request(player);
        ContributionRuntime.shop()
                .offer(id)
                .whenComplete(
                        (offer, error) ->
                                source.getServer()
                                        .execute(
                                                () -> {
                                                    if (!current(player, request)) return;
                                                    if (error != null) failure(source);
                                                    else if (offer == null)
                                                        source.sendFailure(
                                                                Component.literal("商品不存在"));
                                                    else if (!clientUi(player))
                                                        ShopDialogs.editor(source, offer, message);
                                                    else
                                                        send(
                                                                source,
                                                                new Snapshot(
                                                                        "edit", -1, List.of(), true,
                                                                        offer, message));
                                                }));
    }

    public static void create(CommandSourceStack source) {
        if (!ready(source) || !admin(source)) return;
        request(source.getPlayer());
        if (!clientUi(source.getPlayer())) {
            ShopDialogs.editor(source, null, "");
            return;
        }
        send(source, new Snapshot("create", -1, List.of(), true, null, ""));
    }

    public static void rememberPage(ServerPlayer player, int page, boolean admin) {
        REQUESTS.rememberPage(player.getUUID(), page, admin);
    }

    public static int lastPage(ServerPlayer player, boolean admin) {
        return REQUESTS.page(player.getUUID(), admin);
    }

    public static long request(ServerPlayer player) {
        return REQUESTS.begin(player.getUUID());
    }

    public static boolean current(ServerPlayer player, long request) {
        return !player.hasDisconnected()
                && REQUESTS.current(player.getUUID(), request)
                && player.level().getServer().getPlayerList().getPlayer(player.getUUID()) == player;
    }

    private static boolean ready(CommandSourceStack source) {
        if (source.getPlayer() == null) {
            source.sendFailure(Component.literal("请在游戏内打开商店"));
            return false;
        }
        if (ContributionRuntime.shop() == null || ContributionRuntime.accounts() == null) {
            failure(source);
            return false;
        }
        return true;
    }

    private static void failure(CommandSourceStack source) {
        source.sendFailure(Component.literal("商店数据暂时不可用，请稍后重试"));
    }

    private static void send(CommandSourceStack source, Snapshot snapshot) {
        var player = source.getPlayer();
        if (player == null) return;
        String json = JSON.toJson(snapshot);
        if (!ShopSnapshotPayload.fits(json)) {
            if (snapshot.offers().isEmpty()) {
                failure(source);
                return;
            }
            // Component-rich catalogs can exceed the custom-payload byte limit. Reuse the same
            // query and let vanilla paginate instead of dropping late entries or disconnecting.
            VANILLA.add(player.getUUID());
            ShopDialogs.present(
                    source,
                    snapshot.offers(),
                    0,
                    snapshot.view().equals("admin"),
                    "目录较大，已切换原版分页。" + snapshot.message());
            return;
        }
        ServerPlayNetworking.send(player, new ShopSnapshotPayload(json));
        UiPage.shop(snapshot.view()).sent(player.getUUID(), true);
    }
}
