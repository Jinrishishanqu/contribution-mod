package cn.contribution.mail;

import static cn.contribution.account.AccountService.bytesUuid;
import static cn.contribution.account.AccountService.uuidBytes;

import cn.contribution.ContributionMod;
import cn.contribution.database.DatabaseService;

import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Only the server thread changes poll state. Workers see immutable UUIDs, never live players. */
final class MailReminders {
    private static final int POLL_TICKS = 400;
    private static final int RECONCILE_TICKS = 6000;
    private final Map<UUID, Long> reminded = new HashMap<>();
    private boolean pending, joined;
    private int next, refresh;
    private long checkedThrough = -1;

    record Alerts(long newest, Map<UUID, Long> ids) {}

    void joined(UUID id) {
        forget(id);
        joined = true;
    }

    void forget(UUID id) {
        reminded.remove(id);
    }

    void tick(MinecraftServer server, DatabaseService db) {
        int tick = server.getTickCount();
        if (pending || (!joined && tick - next < 0)) return;
        // Auto-increment order can differ from commit order. Periodically reconcile even
        // when the high-water mark has not moved, and always check new connections.
        long previous = (joined || tick - refresh >= 0) ? -1 : checkedThrough;
        next = tick + POLL_TICKS;
        joined = false;
        var players = server.getPlayerList().getPlayers();
        if (players.isEmpty()) return;
        var online = players.stream().map(p -> p.getUUID()).toList();
        pending = true;
        db.transaction(c -> poll(c, online, previous))
                .whenComplete(
                        (alerts, failure) ->
                                server.execute(
                                        () -> complete(server, tick, previous, alerts, failure)));
    }

    private void complete(
            MinecraftServer server, int tick, long previous, Alerts alerts, Throwable failure) {
        pending = false;
        if (failure != null) {
            ContributionMod.LOGGER.warn("Mail reminder delayed", failure);
            return;
        }
        checkedThrough = alerts.newest;
        if (previous < 0) refresh = tick + RECONCILE_TICKS;
        alerts.ids.forEach(
                (id, number) -> {
                    var player = server.getPlayerList().getPlayer(id);
                    if (player == null
                            || player.hasDisconnected()
                            || number <= reminded.getOrDefault(id, 0L)) return;
                    reminded.put(id, number);
                    player.sendSystemMessage(
                            Component.literal("【服务器邮局】有未读邮件  · 打开信箱")
                                    .withStyle(
                                            style ->
                                                    style.withColor(0x75DBB0)
                                                            .withClickEvent(
                                                                    new ClickEvent.RunCommand(
                                                                            "/mail unread"))));
                });
    }

    static Alerts poll(Connection c, List<UUID> online, long previous) throws SQLException {
        long newest;
        try (var q = c.prepareStatement("SELECT MAX(letter_id) FROM post_letter");
                var r = q.executeQuery()) {
            r.next();
            newest = r.getLong(1);
        }
        if (newest == previous) return new Alerts(newest, Map.of());
        // Only a contiguous step can be answered by one primary-key lookup. Joins,
        // reconciliation, rollbacks and gaps still need a full inbox query.
        long single = previous >= 0 && newest - previous == 1 ? newest : 0;
        return new Alerts(newest, unread(c, online, single));
    }

    private static final String VISIBLE =
            """
            (l.receiver_uuid = a.player_uuid OR l.receiver_uuid IS NULL)
            AND NOT EXISTS (SELECT 1 FROM post_receipt r
                            WHERE r.player_uuid = a.player_uuid AND r.letter_id = l.letter_id)
            """;
    private static final String ONE_LETTER =
            "SELECT a.player_uuid, l.letter_id FROM post_letter l CROSS JOIN contribution_account a"
                    + " WHERE l.letter_id = ? AND "
                    + VISIBLE
                    + " AND a.player_uuid IN (";
    private static final String LATEST =
            "SELECT a.player_uuid, (SELECT l.letter_id FROM post_letter l WHERE "
                    + VISIBLE
                    + " ORDER BY l.letter_id DESC LIMIT 1)"
                    + " FROM contribution_account a WHERE a.player_uuid IN (";

    private static Map<UUID, Long> unread(Connection c, List<UUID> online, long single)
            throws SQLException {
        if (online.isEmpty()) return Map.of();
        var result = new HashMap<UUID, Long>();
        var in = String.join(",", Collections.nCopies(online.size(), "?"));
        String sql = single > 0 ? ONE_LETTER : LATEST;
        try (var q = c.prepareStatement(sql + in + ")")) {
            int index = 1;
            if (single > 0) q.setLong(index++, single);
            for (var player : online) q.setBytes(index++, uuidBytes(player));
            try (var r = q.executeQuery()) {
                while (r.next()) {
                    long newest = r.getLong(2);
                    if (newest > 0) result.put(bytesUuid(r.getBytes(1)), newest);
                }
            }
        }
        return result;
    }
}
