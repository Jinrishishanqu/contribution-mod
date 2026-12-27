package cn.contribution.shop;

import static cn.contribution.account.AccountService.uuidBytes;

import cn.contribution.ContributionMod;
import cn.contribution.database.DatabaseService;
import cn.contribution.database.DatabaseState;

import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** Server-thread sessions. Only positive unlocks are cached, never a denial. */
public final class SkinAudit {
    static final int INTERVAL = 6000;
    private final MinecraftServer server;
    private final DatabaseService database;
    private final Map<UUID, Session> online = new HashMap<>();
    private final ArrayDeque<Session> schedule = new ArrayDeque<>();

    private static final class Session {
        final ServerGamePacketListenerImpl connection;
        final UUID id;
        final Set<String> owned = new HashSet<>();
        int due;
        boolean pending, ready;

        Session(ServerPlayer player, int tick) {
            connection = player.connection;
            id = player.getUUID();
            due = tick + INTERVAL;
        }
    }

    public SkinAudit(MinecraftServer server, DatabaseService database) {
        this.server = server;
        this.database = database;
    }

    /** Account registration and database recovery share this path. */
    public void joined(ServerPlayer player) {
        var session = new Session(player, server.getTickCount());
        var old = online.put(session.id, session);
        if (old != null) schedule.remove(old);
        schedule.addLast(session);
        refresh(session, player, null);
    }

    public void left(ServerPlayer player) {
        var session = online.get(player.getUUID());
        if (session != null && session.connection == player.connection) {
            online.remove(session.id);
            schedule.remove(session);
        }
    }

    public void clear() {
        online.clear();
        schedule.clear();
    }

    /** May be called by a JDBC completion. Never touch the player or the cache on that thread. */
    public void unlocked(DatabaseService source, UUID id, String key) {
        if (database != source) return;
        server.execute(
                () -> {
                    var session = online.get(id);
                    if (session != null) session.owned.add(key);
                });
    }

    /**
     * FIFO stays ordered across tick counter wrap. Spread simultaneous joins over successive ticks.
     */
    public void tick(int tick) {
        var session = schedule.peekFirst();
        if (session == null || tick - session.due < 0) return;
        schedule.removeFirst();
        session.due = tick + INTERVAL;
        schedule.addLast(session);
        if (session.pending || database.state() != DatabaseState.AVAILABLE) return;
        var player = session.connection.player;
        if (!current(session, player)) return;
        if (!session.ready) {
            refresh(session, player, null);
            return;
        }
        var review = new EquippedSkins(player::getItemBySlot, using(player), session.owned);
        if (review.needsConfirmation()) refresh(session, player, review);
    }

    private boolean current(Session session, ServerPlayer player) {
        return online.get(session.id) == session
                && !player.hasDisconnected()
                && player.isAlive()
                && server.getPlayerList().getPlayer(session.id) == player;
    }

    private static EquipmentSlot using(ServerPlayer player) {
        if (!player.isUsingItem()) return null;
        return player.getUsedItemHand() == InteractionHand.MAIN_HAND
                ? EquipmentSlot.MAINHAND
                : EquipmentSlot.OFFHAND;
    }

    private void refresh(Session session, ServerPlayer player, EquippedSkins review) {
        session.pending = true;
        load(database, session.id)
                .whenCompleteAsync(
                        (keys, failure) -> {
                            if (online.get(session.id) != session) return;
                            session.pending = false;
                            if (failure != null) {
                                ContributionMod.LOGGER.warn(
                                        "Skin ownership check deferred: {}", failure.toString());
                                return;
                            }
                            if (keys == null || database.state() != DatabaseState.AVAILABLE) return;
                            // A grant may have committed after the read started. Never replace
                            // newer unlocks.
                            session.owned.addAll(keys);
                            session.ready = true;
                            if (review == null || !current(session, player)) return;
                            String message =
                                    review.restore(
                                            player::getItemBySlot,
                                            player::setItemSlot,
                                            using(player),
                                            session.owned);
                            if (message != null) {
                                player.containerMenu.broadcastChanges();
                                player.sendOverlayMessage(Component.literal(message));
                            }
                        },
                        server);
    }

    /** A missing account is not an empty wardrobe. This also includes unlisted skins. */
    static CompletableFuture<Set<String>> load(DatabaseService db, UUID player) {
        return db.transaction(
                c -> {
                    try (var q =
                            c.prepareStatement(
                                    "SELECT p.cosmetic_key FROM contribution_account a LEFT JOIN"
                                        + " player_cosmetic p ON p.player_uuid=a.player_uuid WHERE"
                                        + " a.player_uuid=?")) {
                        q.setBytes(1, uuidBytes(player));
                        try (var r = q.executeQuery()) {
                            if (!r.next()) return null;
                            Set<String> result = new HashSet<>();
                            do {
                                String key = r.getString(1);
                                if (key != null && key.startsWith("skin/")) result.add(key);
                            } while (r.next());
                            return result;
                        }
                    }
                });
    }
}
