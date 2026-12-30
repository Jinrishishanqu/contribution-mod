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
            String message,
            ShopReview review,
            UUID rejectedOrder) {
        public Snapshot(
                String view,
                int balance,
                List<ShopOffer> offers,
                boolean admin,
                ShopOffer editing,
                String message) {
            this(view, balance, offers, admin, editing, message, null, null);
        }
    }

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

    public static void rejected(CommandSourceStack source, UUID order, String message) {
        var player = source.getPlayer();
        if (player != null && !player.hasDisconnected() && clientUi(player)) {
            send(
                    source,
                    new Snapshot(
                            "rejected", -1, List.of(), admin(source), null, message, null, order));
        }
    }

    private static void catalog(CommandSourceStack source, String view) {
        var player = source.getPlayer();
        if (!ready(source)) return;
        if (!clientUi(player)) {
            ShopDialogs.page(source, view.equals("catalog") ? 0 : -1);
            return;
        }
        long request = request(player);
        // Permission checks and player access belong on the server thread. Encode the plain
        // snapshot in the query completion, after JDBC has returned its lease.
        boolean management = admin(source);
        var id = player.getUUID();
        ContributionRuntime.shop()
                .offers(id)
                .thenCombine(
                        ContributionRuntime.accounts().account(AccountTarget.byUuid(id)),
                        (offers, account) ->
                                prepare(
                                        new Snapshot(
                                                view,
                                                account.map(value -> value.balance()).orElse(-1),
                                                offers,
                                                management,
                                                null,
                                                "")))
                .whenComplete(
                        (packet, error) ->
                                source.getServer()
                                        .execute(
                                                () -> {
                                                    if (!current(player, request)
                                                            || !clientUi(player)) return;
                                                    if (error != null
                                                            || packet.snapshot().balance() < 0)
                                                        failure(source);
                                                    else deliver(source, packet);
                                                }));
    }

    public static void review(CommandSourceStack source, long id, int quantity, Long revision) {
        if (!ready(source)) return;
        var player = source.getPlayer();
        long request = request(player);
        ContributionRuntime.shop()
                .review(player.getUUID(), id, quantity, revision)
                .whenComplete(
                        (review, error) ->
                                source.getServer()
                                        .execute(
                                                () -> {
                                                    if (!current(player, request)) return;
                                                    if (error != null || review == null) {
                                                        String message =
                                                                error != null
                                                                        ? "无法核对订单，请稍后重试"
                                                                        : "商品未上架或账户不可用，请刷新商店";
                                                        source.sendFailure(
                                                                Component.literal(message));
                                                        feedback(source, message);
                                                        return;
                                                    }
                                                    if (clientUi(player))
                                                        send(
                                                                source,
                                                                new Snapshot(
                                                                        "review",
                                                                        review.balance(),
                                                                        List.of(),
                                                                        admin(source),
                                                                        null,
                                                                        "",
                                                                        review,
                                                                        null));
                                                    else ShopDialogs.review(source, review);
                                                }));
    }

    // A forced player-only native catalog must never make admin payloads visible to vanilla.
    private static boolean adminUi(CommandSourceStack source) {
        if (!ready(source) || !admin(source)) return false;
        var player = source.getPlayer();
        if (!admin(player.createCommandSourceStack())) {
            source.sendFailure(Component.literal("商品管理权限已失效"));
            return false;
        }
        if (!ServerPlayNetworking.canSend(player, ShopSnapshotPayload.TYPE)) {
            source.sendFailure(Component.literal("商品管理界面需要安装本模组，请使用管理员命令操作"));
            return false;
        }
        VANILLA.remove(player.getUUID());
        return true;
    }

    public static void management(CommandSourceStack source) {
        management(source, "");
    }

    public static void management(CommandSourceStack source, String message) {
        if (!adminUi(source)) return;
        var player = source.getPlayer();
        long request = request(player);
        ContributionRuntime.shop()
                .offers(true)
                .thenApply(
                        offers -> prepare(new Snapshot("admin", -1, offers, true, null, message)))
                .whenComplete(
                        (packet, error) ->
                                source.getServer()
                                        .execute(
                                                () -> {
                                                    if (!current(player, request)) return;
                                                    if (error != null) failure(source);
                                                    else deliver(source, packet);
                                                }));
    }

    public static void edit(CommandSourceStack source, long id, String message) {
        if (!adminUi(source)) return;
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
                                                    else
                                                        send(
                                                                source,
                                                                new Snapshot(
                                                                        "edit", -1, List.of(), true,
                                                                        offer, message));
                                                }));
    }

    public static void create(CommandSourceStack source) {
        if (!adminUi(source)) return;
        request(source.getPlayer());
        send(source, new Snapshot("create", -1, List.of(), true, null, ""));
    }

    public static void rememberPage(ServerPlayer player, int page) {
        REQUESTS.rememberPage(player.getUUID(), page);
    }

    public static int lastPage(ServerPlayer player) {
        return REQUESTS.page(player.getUUID());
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
        deliver(source, prepare(snapshot));
    }

    // An oversized player catalog must remain available to the native paginator. Never
    // send a truncated JSON document or repeat the database query to build the fallback.
    record Prepared(Snapshot snapshot, boolean management, ShopSnapshotPayload payload) {}

    static Prepared prepare(Snapshot snapshot) {
        boolean management =
                switch (snapshot.view()) {
                    case "admin", "edit", "create" -> true;
                    default -> false;
                };
        String json = JSON.toJson(snapshot);
        if (management && !ShopSnapshotPayload.fits(json)) {
            // Keep every offer editable. Full components and descriptions arrive with /shop admin
            // edit.
            if (!snapshot.offers().isEmpty()) {
                var compact =
                        snapshot.offers().stream()
                                .map(
                                        o ->
                                                new ShopOffer(
                                                        o.id(),
                                                        o.name(),
                                                        o.itemId(),
                                                        o.itemCount(),
                                                        o.price(),
                                                        "",
                                                        o.listed(),
                                                        o.sortOrder(),
                                                        o.revision(),
                                                        o.itemId(),
                                                        o.cosmeticKey(),
                                                        false,
                                                        false))
                                .toList();
                json =
                        JSON.toJson(
                                new Snapshot(
                                        "admin",
                                        -1,
                                        compact,
                                        true,
                                        null,
                                        "目录过大，已简化预览。编辑时读取完整内容。" + snapshot.message()));
            }
        }
        return new Prepared(
                snapshot,
                management,
                ShopSnapshotPayload.fits(json) ? new ShopSnapshotPayload(json) : null);
    }

    private static void deliver(CommandSourceStack source, Prepared packet) {
        var player = source.getPlayer();
        if (player == null || player.hasDisconnected()) return;
        if (packet.management() ? !adminUi(source) : !clientUi(player)) return;
        var snapshot = packet.snapshot();
        if (packet.payload() == null) {
            if (packet.management() || snapshot.offers().isEmpty()) {
                failure(source);
                return;
            }
            // Component-rich catalogs can exceed the custom-payload byte limit. Reuse the same
            // query and let vanilla paginate instead of dropping late entries or disconnecting.
            VANILLA.add(player.getUUID());
            ShopDialogs.present(source, snapshot.offers(), 0, "目录较大，已切换原版分页。" + snapshot.message());
            return;
        }
        ServerPlayNetworking.send(player, packet.payload());
        UiPage.shop(snapshot.view()).sent(player.getUUID(), true);
    }
}
