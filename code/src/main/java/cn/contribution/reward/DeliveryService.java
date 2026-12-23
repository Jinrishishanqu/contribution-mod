package cn.contribution.reward;

import cn.contribution.account.AccountService;
import cn.contribution.database.DatabaseService;

import net.minecraft.core.registries.BuiltInRegistries;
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
    private final Set<UUID> busy = new HashSet<>();

    private final Set<UUID> requested = new HashSet<>();

    public DeliveryService(DatabaseService database) {
        this.database = database;
    }

    public void claim(ServerPlayer player) {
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
        return database.transaction(
                connection -> {
                    long started = System.nanoTime();
                    // The timestamp is generated on the database, as is the expiry check. Keep
                    // it as a generation marker so a late completion cannot retire a newer lease.
                    try (var query =
                            connection.prepareStatement(
                                    """
                                    SELECT delivery_id, item_id, item_count, item_spec,
                                           TIMESTAMPADD(MINUTE, 2, CURRENT_TIMESTAMP(6))
                                    FROM reward_delivery
                                    WHERE player_uuid = ? AND (status = 'PENDING' OR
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

    private void deliver(MinecraftServer server, UUID uuid, Delivery delivery) {
        // Resolve the active player on the server thread, including after a respawn.
        var player = server.getPlayerList().getPlayer(uuid);
        if (player == null || player.hasDisconnected() || !delivery.fresh(System.nanoTime())) {
            acknowledge(server, uuid, delivery, false);
            return;
        }
        ItemStack prototype;
        try {
            prototype =
                    cn.contribution.shop.ItemStackSpec.parse(
                            server.registryAccess(), delivery.itemId());
            if (prototype.isEmpty() || prototype.getMaxStackSize() <= 0)
                throw new IllegalArgumentException("Empty delivery");
        } catch (Exception invalid) {
            cn.contribution.ContributionMod.LOGGER.warn(
                    "Invalid pending item {}; leaving it queued", delivery.id(), invalid);
            // Let the original lease expire so another valid delivery isn't blocked.
            finish(server, uuid, false);
            return;
        }
        int remaining = delivery.count();
        while (remaining > 0) {
            int size = Math.min(remaining, prototype.getMaxStackSize());
            ItemStack stack = prototype.copyWithCount(size);
            player.getInventory().add(stack);
            if (!stack.isEmpty())
                player.drop(stack, false, net.minecraft.util.Prediction.SERVER_ONLY);
            remaining -= size;
        }
        acknowledge(server, uuid, delivery, true);
    }

    private void acknowledge(MinecraftServer server, UUID uuid, Delivery delivery, boolean sent) {
        complete(delivery, sent)
                .whenComplete(
                        (changed, error) ->
                                server.execute(
                                        () -> {
                                            if (error != null || !Boolean.TRUE.equals(changed)) {
                                                cn.contribution.ContributionMod.LOGGER.warn(
                                                        "Could not confirm delivery {} (sent={});"
                                                            + " check its lease before retrying",
                                                        delivery.id(),
                                                        sent,
                                                        error);
                                                finish(server, uuid, false);
                                                return;
                                            }
                                            finish(server, uuid, sent);
                                        }));
    }

    CompletableFuture<Boolean> complete(Delivery delivery, boolean sent) {
        return database.transaction(
                connection -> {
                    String update =
                            sent
                                    ? "status='DELIVERED', delivered_at=CURRENT_TIMESTAMP(6)"
                                    : "status='PENDING'";
                    try (var mark =
                            connection.prepareStatement(
                                    "UPDATE reward_delivery SET "
                                            + update
                                            + ", lease_until=NULL WHERE delivery_id=? AND"
                                            + " status='CLAIMING' AND lease_until=?")) {
                        mark.setBytes(1, AccountService.uuidBytes(delivery.id()));
                        mark.setObject(2, delivery.lease());
                        return mark.executeUpdate() == 1;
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
