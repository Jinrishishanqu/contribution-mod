package cn.contribution.shop;

import cn.contribution.account.AccountService;
import cn.contribution.account.EconomyLedger;
import cn.contribution.config.ServerConfig;
import cn.contribution.database.DatabaseService;
import cn.contribution.reward.DeliveryService;
import cn.contribution.reward.RewardConfigGuard;
import cn.contribution.telemetry.Telemetry;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** Shared catalog operations and purchases; all database work runs on the bounded worker pool. */
public final class ShopService {
    private final DatabaseService database;
    private final ServerConfig config;

    public ShopService(DatabaseService database, ServerConfig config) {
        this.database = database;
        this.config = config;
    }

    public CompletableFuture<List<ShopOffer>> offers(boolean includeUnlisted) {
        return database.transaction(connection -> ShopCatalog.list(connection, includeUnlisted));
    }

    /** An unlisted product stays in the owner's wardrobe. One indexed join per catalog request. */
    public CompletableFuture<List<ShopOffer>> offers(UUID player) {
        return database.transaction(connection -> ShopCatalog.list(connection, false, player));
    }

    public CompletableFuture<List<Cosmetic>> showcase(UUID player) {
        return database.transaction(
                connection -> {
                    List<Cosmetic> result = new java.util.ArrayList<>();
                    try (var stmt =
                            connection.prepareStatement(
                                    "SELECT cosmetic_key FROM player_cosmetic WHERE player_uuid=?"
                                            + " AND equipped=TRUE ORDER BY cosmetic_key")) {
                        stmt.setBytes(1, AccountService.uuidBytes(player));
                        try (var rows = stmt.executeQuery()) {
                            while (rows.next()) {
                                var item = Cosmetic.catalog().get(rows.getString(1));
                                if (item != null && !item.skin()) result.add(item);
                            }
                        }
                    }
                    if (result.stream().noneMatch(item -> item.category().equals("称号"))) {
                        var title =
                                cn.contribution.title.TitleService.extraDisplay(connection, player);
                        if (title != null) result.addFirst(title);
                    }
                    return List.copyOf(result);
                });
    }

    public CompletableFuture<ShopOffer> preview(UUID player, long id) {
        return database.transaction(
                connection -> {
                    var offer = ShopCatalog.find(connection, Long.toString(id), false);
                    if (offer == null) return null;
                    if (offer.cosmetic() == null)
                        return offer.cosmeticKey() == null && offer.listed() ? offer : null;
                    Boolean worn = owned(connection, player, offer.cosmeticKey());
                    if (worn != null) return offer.withOwnership(worn);
                    return offer.listed() ? offer : null;
                });
    }

    public CompletableFuture<Cosmetic> equip(UUID player, long id, boolean show) {
        return database.transaction(
                connection -> {
                    var offer = ShopCatalog.find(connection, Long.toString(id), false);
                    if (offer == null
                            || offer.cosmetic() == null
                            || owned(connection, player, offer.cosmeticKey()) == null) return null;
                    Cosmetic item = offer.cosmetic();
                    if (item.skin()) return show ? item : null;
                    if (show && item.category().equals("称号"))
                        cn.contribution.title.TitleService.beforeShopEquip(connection, player);
                    // Keep at most one display per category. No player inventory or tick callbacks.
                    try (var stmt =
                            connection.prepareStatement(
                                    "UPDATE player_cosmetic SET equipped=? WHERE player_uuid=? AND"
                                            + " cosmetic_key=?")) {
                        stmt.setBytes(2, AccountService.uuidBytes(player));
                        for (var other : Cosmetic.catalog().values()) {
                            if (other.skin()
                                    || !other.category().equals(item.category())
                                    || (!show && !other.equals(item))) continue;
                            stmt.setBoolean(1, show && other.equals(item));
                            stmt.setString(3, other.key());
                            stmt.addBatch();
                        }
                        stmt.executeBatch();
                    }
                    return item;
                });
    }

    /** null means not purchased. False is still a permanent entitlement. */
    static Boolean owned(java.sql.Connection connection, UUID player, String key)
            throws java.sql.SQLException {
        try (var stmt =
                connection.prepareStatement(
                        "SELECT equipped FROM player_cosmetic WHERE player_uuid=? AND"
                                + " cosmetic_key=?")) {
            stmt.setBytes(1, AccountService.uuidBytes(player));
            stmt.setString(2, key);
            try (var rows = stmt.executeQuery()) {
                return rows.next() ? rows.getBoolean(1) : null;
            }
        }
    }

    public CompletableFuture<ShopOffer> offer(long id) {
        return database.transaction(
                connection -> ShopCatalog.find(connection, Long.toString(id), false));
    }

    public CompletableFuture<ShopCatalog.Result> create(ShopCatalog.Change change) {
        if (DeliveryService.findItem(change.itemId()) == null)
            return CompletableFuture.completedFuture(new ShopCatalog.Result(false, "物品不存在", 0));
        return database.transaction(connection -> ShopCatalog.create(connection, change));
    }

    public CompletableFuture<ShopCatalog.Result> modify(
            long id, ShopCatalog.Change change, Long expectedRevision) {
        if (change.itemId() != null && DeliveryService.findItem(change.itemId()) == null)
            return CompletableFuture.completedFuture(new ShopCatalog.Result(false, "物品不存在", id));
        return database.transaction(
                connection -> ShopCatalog.modify(connection, id, change, expectedRevision));
    }

    public CompletableFuture<String> buy(UUID player, String offerId, int quantity, UUID orderId) {
        return buy(player, offerId, quantity, orderId, null);
    }

    public CompletableFuture<String> buy(
            UUID player, String offerId, int quantity, UUID orderId, Long expectedRevision) {
        return purchase(player, offerId, quantity, orderId, expectedRevision)
                .thenApply(Purchase::message);
    }

    public record Purchase(boolean success, boolean physical, String message) {
        static Purchase rejected(String message) {
            return new Purchase(false, false, message);
        }
    }

    /**
     * Never pass an offer identifier from the request, item components or catalog prose to logs.
     */
    private record OrderAttempt(UUID player, int quantity) {
        Purchase reject(ShopOffer offer, String code, String message) {
            if (Telemetry.enabled()) observe(offer, 0, code);
            return Purchase.rejected(message);
        }

        void outside(String code) {
            if (Telemetry.enabled())
                Telemetry.event(
                        "shop_reject",
                        player,
                        "offer_id",
                        0,
                        "revision",
                        0,
                        "product",
                        "unknown",
                        "cosmetic",
                        "none",
                        "quantity",
                        quantity,
                        "unit_price",
                        0,
                        "paid",
                        0,
                        "code",
                        code);
        }

        void observe(ShopOffer offer, long paid, String code) {
            Cosmetic cosmetic = offer == null ? null : offer.cosmetic();
            String product =
                    offer == null
                            ? "unknown"
                            : offer.cosmeticKey() == null
                                    ? "physical"
                                    : cosmetic == null
                                            ? "unknown"
                                            : cosmetic.skin() ? "skin" : "vanity";
            String key = cosmetic == null ? "none" : cosmetic.key();
            if (code == null) {
                Telemetry.committed(
                        "shop_purchase",
                        player,
                        "offer_id",
                        offer.id(),
                        "revision",
                        offer.revision(),
                        "product",
                        product,
                        "cosmetic",
                        key,
                        "quantity",
                        quantity,
                        "unit_price",
                        offer.price(),
                        "paid",
                        paid);
            } else {
                Telemetry.committed(
                        "shop_reject",
                        player,
                        "offer_id",
                        offer == null ? 0 : offer.id(),
                        "revision",
                        offer == null ? 0 : offer.revision(),
                        "product",
                        product,
                        "cosmetic",
                        key,
                        "quantity",
                        quantity,
                        "unit_price",
                        offer == null ? 0 : offer.price(),
                        "paid",
                        0,
                        "code",
                        code);
            }
        }
    }

    public CompletableFuture<ShopReview> review(
            UUID player, long offer, int quantity, Long expectedRevision) {
        return database.transaction(
                db -> ShopReview.prepare(db, player, offer, quantity, expectedRevision));
    }

    public CompletableFuture<String> orderStatus(UUID player, UUID order) {
        return database.transaction(db -> ShopReview.status(db, player, order));
    }

    public CompletableFuture<Purchase> confirm(UUID player, UUID order) {
        return retry(player, order, null, 0);
    }

    /** An absent legacy order is never re-created at a new price. Only a valid review can spend. */
    public CompletableFuture<Purchase> retry(
            UUID player, UUID order, String requestedOffer, int requestedQuantity) {
        return CosmeticGrants.transaction(
                database,
                (connection, grants) -> {
                    var terms = ShopReview.lock(connection, order);
                    if (terms != null && !terms.player().equals(player))
                        return Purchase.rejected("订单不存在或不属于当前玩家");
                    String id;
                    int quantity;
                    if (terms != null && !terms.expired()) {
                        id = Long.toString(terms.offer());
                        quantity = terms.quantity();
                    } else {
                        try (var query =
                                connection.prepareStatement(
                                        "SELECT offer_id,quantity FROM shop_order WHERE order_id=?"
                                                + " AND player_uuid=?")) {
                            query.setBytes(1, AccountService.uuidBytes(order));
                            query.setBytes(2, AccountService.uuidBytes(player));
                            try (var row = query.executeQuery()) {
                                if (!row.next()) return Purchase.rejected("订单未成交或核对已过期，请先查订单后重新核对");
                                id = row.getString(1);
                                quantity = row.getInt(2);
                            }
                        }
                    }
                    if (requestedOffer != null) {
                        if (quantity != requestedQuantity)
                            return Purchase.rejected("订单 ID 已用于其他请求");
                        if (!requestedOffer.equals(id)) {
                            ShopOffer alias = ShopCatalog.find(connection, requestedOffer, false);
                            if (alias == null || !Long.toString(alias.id()).equals(id))
                                return Purchase.rejected("订单 ID 已用于其他请求");
                        }
                    }
                    return perform(
                            connection,
                            grants,
                            player,
                            id,
                            quantity,
                            order,
                            terms == null ? null : terms.revision(),
                            terms == null ? null : terms.price(),
                            new OrderAttempt(player, quantity));
                });
    }

    public CompletableFuture<Purchase> purchase(
            UUID player, String offerId, int quantity, UUID orderId, Long expectedRevision) {
        if (quantity < 1 || quantity > 64 || orderId == null) {
            new OrderAttempt(player, 0).outside("invalid");
            return CompletableFuture.completedFuture(Purchase.rejected("购买数量无效"));
        }
        OrderAttempt attempt = new OrderAttempt(player, quantity);
        var purchase =
                CosmeticGrants.transaction(
                        database,
                        (connection, grants) -> {
                            // Direct callers cannot substitute a product or version on a UI-issued
                            // order.
                            var quote = ShopReview.lock(connection, orderId);
                            if (quote != null) return Purchase.rejected("请用核对订单中的确认操作提交");
                            return perform(
                                    connection,
                                    grants,
                                    player,
                                    offerId,
                                    quantity,
                                    orderId,
                                    expectedRevision,
                                    null,
                                    attempt);
                        });
        if (Telemetry.enabled())
            purchase.whenComplete(
                    (result, failure) -> {
                        if (failure != null) attempt.outside("unavailable");
                    });
        return purchase;
    }

    private Purchase perform(
            Connection connection,
            CosmeticGrants grants,
            UUID player,
            String offerId,
            int quantity,
            UUID orderId,
            Long expectedRevision,
            Integer unitPrice,
            OrderAttempt attempt)
            throws Exception {
        // Acquire the product lock before the first snapshot read (MySQL
        // repeatable
        // read).
        ShopOffer offer = ShopCatalog.find(connection, offerId, true);
        if (offer != null && offer.cosmeticKey() != null)
            cn.contribution.auction.AuctionService.lock(connection);
        RewardConfigGuard.require(connection, config);
        try (PreparedStatement replay =
                connection.prepareStatement(
                        "SELECT player_uuid, offer_id, quantity FROM shop_order"
                                + " WHERE order_id = ?")) {
            replay.setBytes(1, AccountService.uuidBytes(orderId));
            try (var row = replay.executeQuery()) {
                if (row.next()) {
                    ShopOffer original = ShopCatalog.find(connection, row.getString(2), false);
                    boolean sameProduct =
                            row.getString(2).equals(offerId)
                                    || (offer != null
                                            && original != null
                                            && offer.id() == original.id());
                    if (!sameProduct
                            || quantity != row.getInt(3)
                            || !java.util.Arrays.equals(
                                    row.getBytes(1), AccountService.uuidBytes(player)))
                        return attempt.reject(offer, "conflict", "订单 ID 已用于其他请求");
                    return original != null && original.cosmeticKey() != null
                            ? new Purchase(true, false, "订单已提交，外观已解锁")
                            : new Purchase(true, true, "订单已提交，可领取物品");
                }
            }
        }
        if (offer == null || !offer.listed())
            return attempt.reject(offer, "unlisted", "商品不存在或已经下架");
        if (config.raidWorld && offer.cosmeticKey() == null)
            return attempt.reject(offer, "world", "请回到生电服购买和领取实物。");
        if ((expectedRevision != null && expectedRevision != offer.revision())
                || (unitPrice != null && unitPrice != offer.price()))
            return attempt.reject(offer, "revision", "商品信息已更新，请刷新商店后购买");
        if (offer.cosmeticKey() != null) {
            if (offer.cosmetic() == null) return attempt.reject(offer, "unsupported", "当前版本不支持该外观");
            if (quantity != 1) return attempt.reject(offer, "cosmetic_quantity", "永久外观只能购买一份");
            if (owned(connection, player, offer.cosmeticKey()) != null)
                return attempt.reject(offer, "owned", "已拥有该外观，无需重复购买");
            if (cn.contribution.auction.AuctionService.leading(
                    connection, player, offer.cosmeticKey()))
                return attempt.reject(offer, "leading", "你正领拍该外观，请在拍卖结束或被超价后再购买");
        }
        if (DeliveryService.findItem(offer.itemId()) == null)
            return attempt.reject(offer, "item", "商品物品无效，请联系管理员");
        long total = (long) offer.price() * quantity;
        long count = (long) offer.itemCount() * quantity;
        if (total > Integer.MAX_VALUE || count > 2304)
            return attempt.reject(offer, "size_limit", "购买数量超过上限");
        EconomyLedger.Result paid =
                EconomyLedger.change(
                        connection,
                        player,
                        -(int) total,
                        false,
                        "SHOP_BUY",
                        "contribution:shop",
                        "商店购买",
                        config.serverId,
                        orderId);
        if (!paid.success()) {
            String code =
                    switch (paid.message()) {
                        case "余额不足" -> "balance";
                        case "账户不存在" -> "account";
                        case "重复请求" -> "conflict";
                        default -> "payment";
                    };
            return attempt.reject(offer, code, paid.message());
        }
        UUID delivery = UUID.randomUUID();
        if (offer.cosmeticKey() != null) {
            grants.insert(connection, player, offer.cosmeticKey(), delivery);
            cn.contribution.mail.PostOffice.send(
                    connection,
                    player,
                    "shop:" + orderId,
                    "award",
                    "新收藏已解锁",
                    "在商店解锁了「" + offer.name() + "」，已计入你的收藏。",
                    "profile album");
        } else
            try (PreparedStatement insert =
                    connection.prepareStatement(
                            "INSERT INTO reward_delivery (delivery_id,"
                                    + " player_uuid, item_id, item_count, source,"
                                    + " item_spec, status, created_at) VALUES (?,"
                                    + " ?, ?, ?, ?, ?, 'PENDING',"
                                    + " CURRENT_TIMESTAMP(6))")) {
                insert.setBytes(1, AccountService.uuidBytes(delivery));
                insert.setBytes(2, AccountService.uuidBytes(player));
                insert.setString(3, offer.itemId());
                insert.setInt(4, (int) count);
                insert.setString(5, "shop:" + offer.id());
                insert.setString(6, offer.itemSpec());
                insert.executeUpdate();
            }
        try (PreparedStatement insert =
                connection.prepareStatement(
                        "INSERT INTO shop_order (order_id, player_uuid,"
                                + " offer_id, quantity, total_price, delivery_id,"
                                + " created_at) VALUES (?, ?, ?, ?, ?, ?,"
                                + " CURRENT_TIMESTAMP(6))")) {
            insert.setBytes(1, AccountService.uuidBytes(orderId));
            insert.setBytes(2, AccountService.uuidBytes(player));
            insert.setString(3, Long.toString(offer.id()));
            insert.setInt(4, quantity);
            insert.setInt(5, (int) total);
            insert.setBytes(6, AccountService.uuidBytes(delivery));
            insert.executeUpdate();
        }
        if (Telemetry.enabled()) attempt.observe(offer, total, null);
        if (offer.cosmetic() != null && offer.cosmetic().wings())
            return new Purchase(
                    true,
                    false,
                    "购买成功，扣除 "
                            + total
                            + " 贡献值。「"
                            + offer.name()
                            + "」已永久解锁。穿上鞘翅或普通添翼胸甲后，使用 /shop equip "
                            + offer.id()
                            + " 更换翼面。");
        if (offer.cosmetic() != null && offer.cosmetic().hat())
            return new Purchase(
                    true,
                    false,
                    "购买成功，扣除 "
                            + total
                            + " 贡献值。「"
                            + offer.name()
                            + "」已永久解锁。戴上头盔或海龟壳，使用 /shop equip "
                            + offer.id()
                            + " 换装。");
        if (offer.cosmetic() != null && offer.cosmetic().armor())
            return new Purchase(
                    true,
                    false,
                    "购买成功，扣除 "
                            + total
                            + " 贡献值。「"
                            + offer.name()
                            + "」整套已永久解锁。"
                            + "请穿好盔甲，使用 /shop equip "
                            + offer.id()
                            + " 一次替换所有兼容部位的外观。");
        if (offer.cosmeticKey() != null)
            return new Purchase(
                    true,
                    false,
                    "购买成功，已永久解锁「"
                            + offer.name()
                            + "」，扣除 "
                            + total
                            + " 贡献值。使用 /shop equip "
                            + offer.id()
                            + " 装备");
        return new Purchase(
                true,
                true,
                "购买成功，商品 #"
                        + offer.id()
                        + " · "
                        + offer.name()
                        + "，扣除 "
                        + total
                        + " 贡献值；物品已进入领取队列");
    }
}
