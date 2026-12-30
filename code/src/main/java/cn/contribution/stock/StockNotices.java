package cn.contribution.stock;

import static cn.contribution.account.AccountService.bytesUuid;
import static cn.contribution.account.AccountService.uuidBytes;

import cn.contribution.ContributionMod;
import cn.contribution.database.DatabaseService;
import cn.contribution.database.DatabaseState;

import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Predicate;

/**
 * One bounded poll per backend. No JDBC connection is held while dispatching on the game thread.
 */
final class StockNotices {
    record Notice(UUID player, long stock, long day, String kind, String message) {}

    private final OnlinePlayerSnapshot online = new OnlinePlayerSnapshot();
    private boolean polling;
    private int nextTick;

    void invalidate() {
        online.invalidate();
    }

    void tick(MinecraftServer server, DatabaseService database) {
        int tick = server.getTickCount();
        if (polling || tick - nextTick < 0 || database.state() != DatabaseState.AVAILABLE) return;
        nextTick = tick + 200;
        if (online.needsRefresh(tick)) {
            online.replace(
                    server.getPlayerList().getPlayers().stream()
                            .map(ServerPlayer::getUUID)
                            .toList(),
                    tick);
        }
        var recipients = online.ids();
        if (recipients.isEmpty()) return;
        polling = true;
        database.transaction(c -> pending(c, recipients))
                .thenComposeAsync(
                        rows ->
                                dispatch(
                                        database,
                                        rows,
                                        notice -> {
                                            var player =
                                                    server.getPlayerList()
                                                            .getPlayer(notice.player());
                                            if (player == null || player.hasDisconnected())
                                                return false;
                                            player.sendSystemMessage(
                                                    Component.literal(notice.message()));
                                            return true;
                                        }),
                        server)
                .whenCompleteAsync(
                        (ignored, failure) -> {
                            polling = false;
                            if (failure != null)
                                ContributionMod.LOGGER.warn(
                                        "Stock notice delivery deferred", failure);
                        },
                        server);
    }

    static List<Notice> pending(Connection c, List<UUID> players) throws SQLException {
        if (players.isEmpty()) return List.of();
        String parameters = String.join(",", Collections.nCopies(players.size(), "?"));
        try (var q =
                c.prepareStatement(
                        "SELECT player_uuid, stock_id, game_day, kind, message FROM stock_notice"
                                + " WHERE delivered_at IS NULL AND player_uuid IN ("
                                + parameters
                                + ")"
                                + " ORDER BY game_day, stock_id, player_uuid, kind LIMIT 100")) {
            for (int i = 0; i < players.size(); i++) q.setBytes(i + 1, uuidBytes(players.get(i)));
            try (var rs = q.executeQuery()) {
                if (!rs.next()) return List.of();
                var result = new ArrayList<Notice>();
                do {
                    result.add(
                            new Notice(
                                    bytesUuid(rs.getBytes(1)),
                                    rs.getLong(2),
                                    rs.getLong(3),
                                    rs.getString(4),
                                    rs.getString(5)));
                } while (rs.next());
                return result;
            }
        }
    }

    // A player can switch servers between the read and dispatch. Only acknowledge messages
    // handed to a live connection. An interrupted acknowledgement may repeat a chat hint.
    static CompletableFuture<Void> dispatch(
            DatabaseService db, List<Notice> rows, Predicate<Notice> send) {
        if (rows.isEmpty()) return CompletableFuture.completedFuture(null);
        var sent = rows.stream().filter(send).toList();
        if (sent.isEmpty()) return CompletableFuture.completedFuture(null);
        return db.transaction(
                c -> {
                    // Watch alerts can replace the same key during the current hour.
                    try (var q =
                            c.prepareStatement(
                                    "UPDATE stock_notice SET delivered_at = CURRENT_TIMESTAMP(6)"
                                        + " WHERE player_uuid = ? AND stock_id = ? AND game_day = ?"
                                        + " AND kind = ? AND delivered_at IS NULL AND message ="
                                        + " ?")) {
                        for (var notice : sent) {
                            q.setBytes(1, uuidBytes(notice.player()));
                            q.setLong(2, notice.stock());
                            q.setLong(3, notice.day());
                            q.setString(4, notice.kind());
                            q.setString(5, notice.message());
                            q.addBatch();
                        }
                        q.executeBatch();
                    }
                    return null;
                });
    }
}
