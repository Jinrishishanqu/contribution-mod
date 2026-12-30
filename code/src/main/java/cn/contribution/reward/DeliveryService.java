package cn.contribution.reward;

import cn.contribution.account.AccountService;
import cn.contribution.database.DatabaseService;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/** Persistent reward mailbox; claim explicitly or when the player joins. */
public final class DeliveryService {
    private final DatabaseService database;
    private final boolean enabled;
    private final Set<UUID> busy = new HashSet<>();

    private final Set<UUID> requested = new HashSet<>();

    public DeliveryService(DatabaseService database) {
        this(database, true);
    }

    public DeliveryService(DatabaseService database, boolean enabled) {
        this.database = database;
        this.enabled = enabled;
    }

    public void claim(ServerPlayer player) {
        if (!enabled) return;
        var server = player.level().getServer();
        if (server.getPlayerList().getPlayer(player.getUUID()) != player
                || player.hasDisconnected()) return;
        claim(server, player.getUUID());
    }

    private void claim(MinecraftServer server, UUID uuid) {
        if (!busy.add(uuid)) {
            // A purchase can commit while a previous empty mailbox read is in flight.
            requested.add(uuid);
            return;
        }
        reserve(uuid)
                .whenComplete(
                        (delivery, error) ->
                                server.execute(
                                        () -> {
                                            if (error != null || delivery == null) {
                                                finish(server, uuid, false);
                                                return;
                                            }
                                            deliver(server, uuid, delivery);
                                        }));
    }

    CompletableFuture<Delivery> reserve(UUID uuid) {
        if (!enabled) return CompletableFuture.completedFuture(null);
        return database.transaction(
                connection -> {
                    long started = System.nanoTime();
                    // The timestamp is generated on the database, as is the expiry check. Keep
                    // it as a generation marker so a late completion cannot retire a newer lease.
                    try (var query =
                            connection.prepareStatement(
                                    """
                                    SELECT delivery_id, item_id, item_count - delivered_count, item_spec,
                                           TIMESTAMPADD(MINUTE, 2, CURRENT_TIMESTAMP(6))
                                    FROM reward_delivery
                                    WHERE player_uuid = ? AND handoff_token IS NULL AND (status = 'PENDING' OR
                                        (status = 'CLAIMING' AND lease_until < CURRENT_TIMESTAMP(6)))
                                    ORDER BY created_at, delivery_id LIMIT 1 FOR UPDATE
                                    """)) {
                        query.setBytes(1, AccountService.uuidBytes(uuid));
                        Delivery delivery;
                        try (var row = query.executeQuery()) {
                            if (!row.next()) return null;
                            String spec = row.getString(4);
                            delivery =
                                    new Delivery(
                                            AccountService.bytesUuid(row.getBytes(1)),
                                            spec == null ? row.getString(2) : spec,
                                            row.getInt(3),
                                            row.getObject(5, LocalDateTime.class),
                                            started);
                        }
                        try (var update =
                                connection.prepareStatement(
                                        "UPDATE reward_delivery SET status='CLAIMING',"
                                                + " lease_until=? WHERE delivery_id=?")) {
                            update.setObject(1, delivery.lease());
                            update.setBytes(2, AccountService.uuidBytes(delivery.id()));
                            if (update.executeUpdate() != 1)
                                throw new java.sql.SQLException("Lost delivery row");
                        }
                        return delivery;
                    }
                });
    }

    // A time-limited reservation can be recycled only before the irreversible inventory step.
    // Once marked, a lost acknowledgement requires reconciliation, never another automatic grant.
    CompletableFuture<Boolean> beginHandoff(Delivery delivery, UUID token) {
        return database.transaction(
                connection -> {
                    try (var mark =
                            connection.prepareStatement(
                                    """
                                    UPDATE reward_delivery SET handoff_token=?,handoff_node=?
                                    WHERE delivery_id=? AND status='CLAIMING' AND lease_until=?
                                        AND lease_until>CURRENT_TIMESTAMP(6) AND handoff_token IS NULL
                                    """)) {
                        mark.setBytes(1, AccountService.uuidBytes(token));
                        mark.setString(2, database.nodeId());
                        mark.setBytes(3, AccountService.uuidBytes(delivery.id()));
                        mark.setObject(4, delivery.lease());
                        return mark.executeUpdate() == 1;
                    }
                });
    }

    private static ServerPlayer active(MinecraftServer server, UUID uuid, Delivery delivery) {
        var player = server.getPlayerList().getPlayer(uuid);
        return player != null
                        && player.isAlive()
                        && !player.hasDisconnected()
                        && delivery.fresh(System.nanoTime())
                ? player
                : null;
    }

    private void deliver(MinecraftServer server, UUID uuid, Delivery delivery) {
        var player = active(server, uuid, delivery);
        if (player == null) {
            acknowledge(server, uuid, delivery, null, 0);
            return;
        }
        ItemStack prototype;
        try {
            prototype =
                    cn.contribution.shop.ItemStackSpec.parse(
                            server.registryAccess(), delivery.itemId());
            cn.contribution.items.FunItems.localizeDelivery(prototype);
            if (prototype.isEmpty() || prototype.getMaxStackSize() <= 0)
                throw new IllegalArgumentException("Empty delivery");
        } catch (Exception invalid) {
            cn.contribution.ContributionMod.LOGGER.warn(
                    "Invalid pending item {}; leaving it queued", delivery.id(), invalid);
            player.sendSystemMessage(Component.literal("待发物品暂不可用，已保留。请联系管理员核查 " + delivery.id()));
            finish(server, uuid, false);
            return;
        }
        if (!DeliveryInventory.hasRoom(player.getInventory().getNonEquipmentItems(), prototype)) {
            acknowledge(server, uuid, delivery, null, 0);
            return;
        }
        UUID token = UUID.randomUUID();
        beginHandoff(delivery, token)
                .whenComplete(
                        (ready, error) ->
                                server.execute(
                                        () -> {
                                            if (error != null || !Boolean.TRUE.equals(ready)) {
                                                if (error != null)
                                                    uncertain(
                                                            server, uuid, delivery, token, 0,
                                                            error);
                                                finish(server, uuid, false);
                                                return;
                                            }
                                            // A player can leave, change servers, die or rearrange
                                            // slots during the SQL round trip.
                                            var recipient = active(server, uuid, delivery);
                                            int inserted = 0;
                                            if (recipient != null) {
                                                var inventory = recipient.getInventory();
                                                try {
                                                    inserted =
                                                            DeliveryInventory.insert(
                                                                    inventory
                                                                            .getNonEquipmentItems(),
                                                                    prototype,
                                                                    delivery.count());
                                                    if (inserted > 0) {
                                                        inventory.setChanged();
                                                        recipient.containerMenu.broadcastChanges();
                                                    }
                                                } catch (RuntimeException interrupted) {
                                                    uncertain(
                                                            server,
                                                            uuid,
                                                            delivery,
                                                            token,
                                                            -1,
                                                            interrupted);
                                                    finish(server, uuid, false);
                                                    return;
                                                }
                                            }
                                            acknowledge(server, uuid, delivery, token, inserted);
                                        }));
    }

    private static void uncertain(
            MinecraftServer server,
            UUID uuid,
            Delivery delivery,
            UUID token,
            int inserted,
            Throwable error) {
        cn.contribution.ContributionMod.LOGGER.warn(
                "Uncertain delivery {} token={} inserted={} remaining before handoff={}; reconcile"
                        + " before retry",
                delivery.id(),
                token,
                inserted,
                delivery.count(),
                error);
        var player = server.getPlayerList().getPlayer(uuid);
        if (player != null)
            player.sendSystemMessage(Component.literal("物品交付结果待核实，请勿重新购买。请联系管理员核查交接号 " + token));
    }

    private void acknowledge(
            MinecraftServer server, UUID uuid, Delivery delivery, UUID token, int inserted) {
        complete(delivery, token, inserted)
                .whenComplete(
                        (changed, error) ->
                                server.execute(
                                        () -> {
                                            if (error != null || !Boolean.TRUE.equals(changed)) {
                                                if (token != null)
                                                    uncertain(
                                                            server, uuid, delivery, token, inserted,
                                                            error);
                                                finish(server, uuid, false);
                                                return;
                                            }
                                            var player = server.getPlayerList().getPlayer(uuid);
                                            int left = delivery.count() - inserted;
                                            if (player != null
                                                    && !player.hasDisconnected()
                                                    && player.isAlive()) {
                                                if (left > 0) {
                                                    player.sendSystemMessage(
                                                            Component.literal(
                                                                            "本笔已放入 "
                                                                                    + inserted
                                                                                    + " 件，还有 "
                                                                                    + left
                                                                                    + " 件待领。腾出背包后 ")
                                                                    .append(
                                                                            Component.literal(
                                                                                            "[点击领取]")
                                                                                    .withStyle(
                                                                                            s ->
                                                                                                    s.withUnderlined(
                                                                                                                    true)
                                                                                                            .withClickEvent(
                                                                                                                    new ClickEvent
                                                                                                                            .RunCommand(
                                                                                                                            "/shop"
                                                                                                                                + " claim")))));
                                                } else
                                                    player.sendSystemMessage(
                                                            Component.literal(
                                                                    "已领取 " + inserted + " 件物品。"));
                                            }
                                            finish(server, uuid, left == 0);
                                        }));
    }

    CompletableFuture<Boolean> complete(Delivery delivery, UUID token, int inserted) {
        if (inserted < 0 || inserted > delivery.count() || token == null && inserted != 0)
            return CompletableFuture.completedFuture(false);
        return database.transaction(
                connection -> {
                    boolean done = inserted == delivery.count();
                    String assign =
                            done
                                    ? "status='DELIVERED', delivered_at=CURRENT_TIMESTAMP(6)"
                                    : "status='PENDING'";
                    try (var mark =
                            connection.prepareStatement(
                                    "UPDATE reward_delivery SET "
                                            + assign
                                            + ", delivered_count=delivered_count+?,"
                                            + " lease_until=NULL, handoff_token=NULL WHERE"
                                            + " delivery_id=? AND status='CLAIMING' AND"
                                            + " lease_until=? AND item_count-delivered_count=?"
                                            + (token == null
                                                    ? " AND handoff_token IS NULL"
                                                    : " AND handoff_token=?"))) {
                        mark.setInt(1, inserted);
                        mark.setBytes(2, AccountService.uuidBytes(delivery.id()));
                        mark.setObject(3, delivery.lease());
                        mark.setInt(4, delivery.count());
                        if (token != null) mark.setBytes(5, AccountService.uuidBytes(token));
                        return mark.executeUpdate() == 1;
                    }
                });
    }

    /**
     * An operator must inspect both the backend log and player data before acknowledging a lost
     * handoff.
     */
    public CompletableFuture<String> resolve(UUID token, int inserted) {
        return resolve(token, inserted, "api");
    }

    public CompletableFuture<String> review(int page, UUID lookup) {
        if (page < 1 || page > 1000000) throw new IllegalArgumentException("页码无效");
        return database.transaction(
                c -> {
                    if (lookup != null) {
                        String previous = receipt(c, lookup);
                        if (previous != null) return previous;
                    }
                    String query =
                            """
                            SELECT d.handoff_token,d.delivery_id,d.player_uuid,a.player_name,d.item_id,d.item_count,d.delivered_count,d.handoff_node,d.lease_until,d.source
                            FROM reward_delivery d LEFT JOIN contribution_account a ON d.player_uuid=a.player_uuid
                            WHERE d.status='CLAIMING' AND d.handoff_token IS NOT NULL AND d.lease_until<CURRENT_TIMESTAMP(6)
                            """
                                    + (lookup == null ? "" : " AND d.handoff_token=?")
                                    + " ORDER BY d.lease_until,d.delivery_id LIMIT 6 OFFSET ?";
                    var out = new StringBuilder();
                    try (var q = c.prepareStatement(query)) {
                        int index = 1;
                        if (lookup != null) q.setBytes(index++, AccountService.uuidBytes(lookup));
                        q.setInt(index, (page - 1) * 5);
                        try (var r = q.executeQuery()) {
                            int count = 0;
                            while (r.next()) {
                                if (++count > 5) {
                                    out.append("\n下一页 /shop admin pending ").append(page + 1);
                                    break;
                                }
                                String node = r.getString(8);
                                out.append("\n交接号 ")
                                        .append(AccountService.bytesUuid(r.getBytes(1)))
                                        .append(" · ")
                                        .append(node.isBlank() ? "原节点未知" : node)
                                        .append(" · 租约到期 ")
                                        .append(r.getObject(9, LocalDateTime.class))
                                        .append(" UTC")
                                        .append("\n交付 ")
                                        .append(AccountService.bytesUuid(r.getBytes(2)))
                                        .append(" · ")
                                        .append(r.getString(10))
                                        .append(" · ")
                                        .append(
                                                java.util.Objects.toString(
                                                        r.getString(4),
                                                        AccountService.bytesUuid(r.getBytes(3))
                                                                .toString()))
                                        .append(" · ")
                                        .append(r.getString(5))
                                        .append(" 总量 ")
                                        .append(r.getInt(6))
                                        .append(" 已确认 ")
                                        .append(r.getInt(7))
                                        .append(" 剩余 ")
                                        .append(r.getInt(6) - r.getInt(7));
                            }
                        }
                    }
                    return out.isEmpty()
                            ? "没有对应的超时交接或回执。"
                            : "待核实 · 第 " + page + " 页 · 请核对存档和原服日志，证据不足请保持隔离。仅填写本次实际入包件数。" + out;
                });
    }

    private static String receipt(java.sql.Connection c, UUID token) throws java.sql.SQLException {
        try (var q =
                c.prepareStatement(
                        "SELECT"
                            + " delivery_id,origin_node,review_node,operator_id,previous_count,inserted_count,remaining_count,reviewed_at"
                            + " FROM delivery_review WHERE handoff_token=?")) {
            q.setBytes(1, AccountService.uuidBytes(token));
            try (var r = q.executeQuery()) {
                if (!r.next()) return null;
                return "已处理 · "
                        + token
                        + " · 交付 "
                        + AccountService.bytesUuid(r.getBytes(1))
                        + " · "
                        + (r.getString(2).isBlank() ? "原节点未知" : r.getString(2))
                        + " → "
                        + r.getString(3)
                        + " · 经办 "
                        + r.getString(4)
                        + " · "
                        + r.getObject(8, LocalDateTime.class)
                        + " UTC · 此前 "
                        + r.getInt(5)
                        + " · 本次 "
                        + r.getInt(6)
                        + " · 当时剩余 "
                        + r.getInt(7);
            }
        }
    }

    public CompletableFuture<String> resolve(UUID token, int inserted, String operator) {
        return database.transaction(
                connection -> {
                    try (var query =
                            connection.prepareStatement(
                                    """
                                    SELECT delivery_id, item_count-delivered_count,delivered_count,handoff_node FROM reward_delivery
                                    WHERE status='CLAIMING' AND handoff_token=? AND lease_until<CURRENT_TIMESTAMP(6) FOR UPDATE
                                    """)) {
                        query.setBytes(1, AccountService.uuidBytes(token));
                        try (var row = query.executeQuery()) {
                            if (!row.next())
                                return java.util.Objects.toString(
                                        receipt(connection, token), "交接号不存在或尚未超时");
                            UUID id = AccountService.bytesUuid(row.getBytes(1));
                            int count = row.getInt(2);
                            if (inserted < 0 || inserted > count)
                                return "本次实际放入件数应在 0 到 " + count + " 之间";
                            try (var mark =
                                    connection.prepareStatement(
                                            "UPDATE reward_delivery SET"
                                                + " delivered_count=delivered_count+?,lease_until=NULL,handoff_token=NULL,"
                                                    + (inserted == count
                                                            ? "status='DELIVERED',delivered_at=CURRENT_TIMESTAMP(6)"
                                                            : "status='PENDING'")
                                                    + " WHERE delivery_id=? AND status='CLAIMING'"
                                                    + " AND handoff_token=?")) {
                                mark.setInt(1, inserted);
                                mark.setBytes(2, AccountService.uuidBytes(id));
                                mark.setBytes(3, AccountService.uuidBytes(token));
                                if (mark.executeUpdate() != 1)
                                    throw new java.sql.SQLException("Lost handoff");
                            }
                            try (var log =
                                    connection.prepareStatement(
                                            "INSERT INTO"
                                                + " delivery_review(handoff_token,delivery_id,origin_node,review_node,operator_id,previous_count,inserted_count,remaining_count)"
                                                + " VALUES(?,?,?,?,?,?,?,?)")) {
                                log.setBytes(1, AccountService.uuidBytes(token));
                                log.setBytes(2, AccountService.uuidBytes(id));
                                log.setString(3, row.getString(4));
                                log.setString(4, database.nodeId());
                                log.setString(5, operator);
                                log.setInt(6, row.getInt(3));
                                log.setInt(7, inserted);
                                log.setInt(8, count - inserted);
                                log.executeUpdate();
                            }
                            return "已核对交付 "
                                    + id
                                    + "，本次确认入包 "
                                    + inserted
                                    + " 件，剩余 "
                                    + (count - inserted)
                                    + " 件可用 /shop claim 领取";
                        }
                    }
                });
    }

    public CompletableFuture<String> pending(UUID player) {
        if (!enabled) return CompletableFuture.completedFuture("实物保留在待领列表，请回到生电服领取。");
        return database.transaction(
                connection -> {
                    try (var query =
                            connection.prepareStatement(
                                    """
                                    SELECT SUM(item_count-delivered_count),
                                        MAX(CASE WHEN handoff_token IS NOT NULL AND lease_until<CURRENT_TIMESTAMP(6) THEN handoff_token END)
                                    FROM reward_delivery WHERE player_uuid=? AND status IN ('PENDING','CLAIMING')
                                    """)) {
                        query.setBytes(1, AccountService.uuidBytes(player));
                        try (var row = query.executeQuery()) {
                            row.next();
                            long remaining = row.getLong(1);
                            byte[] token = row.getBytes(2);
                            return token != null
                                    ? "存在交付结果待核实的物品，请联系管理员核查交接号 " + AccountService.bytesUuid(token)
                                    : remaining == 0
                                            ? "当前没有待发物品"
                                            : "待发队列共 " + remaining + " 件（含正在交付的物品）";
                        }
                    }
                });
    }

    private void finish(MinecraftServer server, UUID uuid, boolean more) {
        busy.remove(uuid);
        if (requested.remove(uuid) || more) {
            var player = server.getPlayerList().getPlayer(uuid);
            if (player != null) claim(player);
        }
    }

    public static Item findItem(String id) {
        Identifier target = Identifier.tryParse(id);
        if (target == null) return null;
        return BuiltInRegistries.ITEM.getOptional(target).orElse(null);
    }

    record Delivery(UUID id, String itemId, int count, LocalDateTime lease, long started) {
        boolean fresh(long now) {
            return now - started < TimeUnit.SECONDS.toNanos(110);
        }
    }
}
