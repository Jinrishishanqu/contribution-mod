package cn.contribution.landmark;

import static cn.contribution.account.AccountService.bytesUuid;
import static cn.contribution.account.AccountService.uuidBytes;

import cn.contribution.ContributionMod;
import cn.contribution.database.DatabaseService;
import cn.contribution.database.DatabaseState;
import cn.contribution.ui.DialogStyle;

import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;

import java.sql.*;
import java.util.*;

/** One bounded query for all local players, with acknowledgements after the server-thread send. */
final class FacilityWorkDelivery {
    private static final int MAX_BATCH = 48;
    private final DatabaseService db;
    private boolean polling;
    private boolean joined;
    private int next;

    FacilityWorkDelivery(DatabaseService db) {
        this.db = db;
    }

    void joined() {
        joined = true;
    }

    record Notice(long number, UUID target, boolean closed, String name, String actor) {}

    static List<Notice> pending(Connection c, List<UUID> online) throws SQLException {
        if (online.isEmpty()) return List.of();
        var rows = new ArrayList<Notice>();
        var placeholders = String.join(",", Collections.nCopies(online.size(), "?"));
        try (var q =
                c.prepareStatement(
                        "SELECT t.repair_id,t.notify_uuid,t.closed_at,l.name,a.player_name FROM"
                            + " facility_repair t JOIN landmark l ON l.landmark_id=t.landmark_id"
                            + " JOIN contribution_account a ON a.player_uuid=CASE WHEN t.closed_at"
                            + " IS NULL OR t.reporter_closed=TRUE THEN t.reporter_uuid ELSE"
                            + " t.assignee_uuid END WHERE t.notify_uuid IN ("
                                + placeholders
                                + ") AND (l.archived=0 OR (l.archived=1 AND t.closed_at IS NOT"
                                + " NULL)) ORDER BY t.repair_id LIMIT "
                                + MAX_BATCH)) {
            for (int i = 0; i < online.size(); i++) q.setBytes(i + 1, uuidBytes(online.get(i)));
            try (var r = q.executeQuery()) {
                while (r.next())
                    rows.add(
                            new Notice(
                                    r.getLong(1),
                                    bytesUuid(r.getBytes(2)),
                                    r.getObject(3) != null,
                                    r.getString(4),
                                    r.getString(5)));
            }
        }
        return List.copyOf(rows);
    }

    /**
     * A stale assignment acknowledgement cannot swallow newer completion feedback, even for
     * self-assignment.
     */
    static void acknowledge(Connection c, List<Notice> notices) throws SQLException {
        try (var q =
                c.prepareStatement(
                        "UPDATE facility_repair SET notify_uuid=NULL WHERE repair_id=? AND"
                                + " notify_uuid=? AND CASE WHEN closed_at IS NULL THEN 0 ELSE 1"
                                + " END=?")) {
            for (var n : notices) {
                q.setLong(1, n.number());
                q.setBytes(2, uuidBytes(n.target()));
                q.setInt(3, n.closed() ? 1 : 0);
                q.addBatch();
            }
            q.executeBatch();
        }
    }

    private static Component message(List<Notice> notices) {
        var n = notices.getFirst();
        String command =
                notices.size() == 1 ? "ticket " + n.number() : n.closed() ? "reported" : "todo";
        String text =
                notices.size() == 1
                        ? n.actor()
                                + (n.closed() ? " 已确认设施恢复" : " 提及你维修")
                                + " · "
                                + n.name()
                                + " #"
                                + n.number()
                        : notices.size() + (n.closed() ? " 份报修已完成" : " 条维修待办");
        return Component.literal("设施管理 · " + text + "  ")
                .withColor(DialogStyle.TEXT)
                .append(
                        Component.literal("查看")
                                .withColor(DialogStyle.JADE)
                                .withStyle(
                                        s ->
                                                s.withUnderlined(true)
                                                        .withClickEvent(
                                                                new ClickEvent.RunCommand(
                                                                        "/facility " + command))));
    }

    private record Recipient(UUID id, boolean closed) {}

    void tick(MinecraftServer server) {
        int tick = server.getTickCount();
        if (polling || (!joined && tick - next < 0) || db.state() != DatabaseState.AVAILABLE)
            return;
        joined = false;
        next = tick + 400;
        var online = server.getPlayerList().getPlayers().stream().map(p -> p.getUUID()).toList();
        if (online.isEmpty()) return;
        polling = true;
        db.transaction(c -> pending(c, online))
                .whenComplete(
                        (notices, failure) ->
                                server.execute(() -> deliver(server, notices, failure)));
    }

    private void deliver(MinecraftServer server, List<Notice> notices, Throwable failure) {
        polling = false;
        if (failure != null || notices.isEmpty()) return;
        var groups = new LinkedHashMap<Recipient, List<Notice>>();
        for (var n : notices)
            groups.computeIfAbsent(
                            new Recipient(n.target(), n.closed()), ignored -> new ArrayList<>())
                    .add(n);

        var sent = new ArrayList<Notice>();
        for (var group : groups.entrySet()) {
            var player = server.getPlayerList().getPlayer(group.getKey().id());
            if (player == null || player.hasDisconnected()) continue;
            player.sendSystemMessage(message(group.getValue()));
            sent.addAll(group.getValue());
        }
        if (sent.isEmpty()) return;
        // Leave notices pending when a recipient moved to another server during the read.
        polling = true;
        db.transaction(
                        c -> {
                            acknowledge(c, sent);
                            return null;
                        })
                .whenComplete((v, error) -> server.execute(() -> finish(error)));
    }

    private void finish(Throwable error) {
        polling = false;
        if (error != null)
            ContributionMod.LOGGER.warn("Facility repair acknowledgements pending", error);
    }
}
