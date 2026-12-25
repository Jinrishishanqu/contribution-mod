package cn.contribution.reward;

import cn.contribution.account.AccountService;
import cn.contribution.account.EconomyLedger;
import cn.contribution.config.ServerConfig;
import cn.contribution.database.DatabaseService;
import cn.contribution.telemetry.Telemetry;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** Activity definitions and one claim per player and event, shared across servers. */
public final class EventCheckinService {
    private final DatabaseService database;
    private final ServerConfig config;
    private final ZoneId zone;

    public EventCheckinService(DatabaseService database, ServerConfig config) {
        this.database = database;
        this.config = config;
        this.zone = ZoneId.of(config.rewards.timeZone);
    }

    public CompletableFuture<String> create(Event event) {
        if (event == null
                || event.id == null
                || !event.id.matches("[a-z0-9_-]{1,64}")
                || event.title == null
                || event.title.isBlank()
                || event.title.codePointCount(0, event.title.length()) > 64
                || event.start == null
                || event.end == null
                || event.start.isAfter(event.end)
                || event.contribution < 0
                || event.itemCount < 0
                || event.itemCount > 2304
                || (event.itemCount > 0 && DeliveryService.findItem(event.itemId) == null)
                || (event.itemCount == 0 && event.itemId != null)
                || !EventRewardRegistry.known(event.rewardKey)
                || (event.rewardKey != null
                        && (event.rewardData == null || event.rewardData.length() > 512))
                || (event.contribution == 0 && event.itemCount == 0 && event.rewardKey == null))
            return CompletableFuture.completedFuture("活动参数或奖励无效");
        return database.transaction(
                connection -> {
                    RewardConfigGuard.require(connection, config);
                    try (PreparedStatement insert =
                            connection.prepareStatement(
                                    "INSERT INTO checkin_event (event_id, title, starts_on,"
                                        + " ends_on, contribution_amount, item_id, item_count,"
                                        + " reward_key, reward_data, created_at) VALUES (?, ?, ?,"
                                        + " ?, ?, ?, ?, ?, ?, CURRENT_TIMESTAMP(6))")) {
                        insert.setString(1, event.id);
                        insert.setString(2, event.title);
                        insert.setObject(3, database.rewardDates().store(event.start));
                        insert.setObject(4, database.rewardDates().store(event.end));
                        insert.setInt(5, event.contribution);
                        insert.setString(6, event.itemId);
                        insert.setInt(7, event.itemCount);
                        insert.setString(8, event.rewardKey);
                        insert.setString(9, event.rewardData);
                        insert.executeUpdate();
                        return "已创建签到活动 " + event.id;
                    }
                });
    }

    public CompletableFuture<List<Event>> list() {
        return listFor(null).thenApply(entries -> entries.stream().map(Entry::event).toList());
    }

    /** One bounded read, with the existing (event_id, player_uuid) key for personal status. */
    public CompletableFuture<List<Entry>> listFor(UUID player) {
        return database.transaction(
                connection -> {
                    RewardConfigGuard.require(connection, config);
                    List<Entry> events = new ArrayList<>();
                    try (PreparedStatement query =
                            connection.prepareStatement(
                                    "SELECT e.event_id, e.title, e.starts_on, e.ends_on,"
                                        + " e.contribution_amount, e.item_id, e.item_count,"
                                        + " e.reward_key, e.reward_data, c.event_id FROM"
                                        + " checkin_event e LEFT JOIN checkin_event_claim c ON"
                                        + " c.event_id=e.event_id AND c.player_uuid=? WHERE"
                                        + " e.ends_on >= ? ORDER BY e.starts_on, e.event_id LIMIT"
                                        + " 50")) {
                        query.setBytes(1, player == null ? null : AccountService.uuidBytes(player));
                        query.setObject(2, database.rewardDates().store(LocalDate.now(zone)));
                        try (ResultSet row = query.executeQuery()) {
                            while (row.next())
                                events.add(new Entry(read(row), row.getString(10) != null));
                        }
                    }
                    return List.copyOf(events);
                });
    }

    public record Entry(Event event, boolean claimed) {
        public String unavailable(LocalDate today) {
            if (claimed) return "已领取";
            if (today.isBefore(event.start())) return "未开始";
            if (today.isAfter(event.end())) return "已结束";
            return "";
        }
    }

    public CompletableFuture<String> claim(UUID player, String id) {
        if (id == null || !id.matches("[a-z0-9_-]{1,64}"))
            return CompletableFuture.completedFuture("活动 ID 无效");
        LocalDate today = LocalDate.now(zone);
        return database.transaction(
                connection -> {
                    RewardConfigGuard.require(connection, config);
                    Event event;
                    try (PreparedStatement query =
                            connection.prepareStatement(
                                    "SELECT event_id, title, starts_on, ends_on,"
                                        + " contribution_amount, item_id, item_count, reward_key,"
                                        + " reward_data FROM checkin_event WHERE event_id = ?")) {
                        query.setString(1, id);
                        try (ResultSet row = query.executeQuery()) {
                            if (!row.next()) return "活动不存在";
                            event = read(row);
                        }
                    }
                    if (today.isBefore(event.start) || today.isAfter(event.end)) return "不在活动签到期限内";
                    try (PreparedStatement reserve =
                            connection.prepareStatement(
                                    "INSERT IGNORE INTO checkin_event_claim (event_id, player_uuid,"
                                            + " claimed_on) VALUES (?, ?, ?)")) {
                        reserve.setString(1, id);
                        reserve.setBytes(2, AccountService.uuidBytes(player));
                        reserve.setObject(3, database.rewardDates().store(today));
                        if (reserve.executeUpdate() == 0) return "这项活动已经签到";
                    }
                    UUID claimId = UUID.randomUUID();
                    if (event.contribution > 0) {
                        EconomyLedger.Result result =
                                EconomyLedger.change(
                                        connection,
                                        player,
                                        event.contribution,
                                        true,
                                        "EVENT_CHECK_IN",
                                        "contribution:event/" + id,
                                        event.title,
                                        config.serverId,
                                        claimId);
                        if (!result.success()) {
                            // The reservation was inserted by this transaction. A business
                            // rejection returns normally and would otherwise consume the claim.
                            try (var release =
                                    connection.prepareStatement(
                                            "DELETE FROM checkin_event_claim WHERE event_id = ? AND"
                                                    + " player_uuid = ?")) {
                                release.setString(1, id);
                                release.setBytes(2, AccountService.uuidBytes(player));
                                if (release.executeUpdate() != 1)
                                    throw new java.sql.SQLException("Lost event claim reservation");
                            }
                            return result.message();
                        }
                    }
                    if (event.itemCount > 0) {
                        try (PreparedStatement insert =
                                connection.prepareStatement(
                                        "INSERT INTO reward_delivery (delivery_id, player_uuid,"
                                            + " item_id, item_count, source, status, created_at)"
                                            + " VALUES (?, ?, ?, ?, ?, 'PENDING',"
                                            + " CURRENT_TIMESTAMP(6))")) {
                            insert.setBytes(1, AccountService.uuidBytes(UUID.randomUUID()));
                            insert.setBytes(2, AccountService.uuidBytes(player));
                            insert.setString(3, event.itemId);
                            insert.setInt(4, event.itemCount);
                            insert.setString(5, "event:" + id);
                            insert.executeUpdate();
                        }
                    }
                    EventRewardRegistry.apply(
                            event.rewardKey, connection, player, claimId, event.rewardData);
                    if (Telemetry.enabled()) {
                        Telemetry.committed(
                                "event_checkin",
                                player,
                                "calendar_day",
                                today.toString(),
                                "amount",
                                event.contribution,
                                "queued_items",
                                event.itemCount,
                                "custom_reward",
                                event.rewardKey != null);
                    }
                    return "活动签到成功：" + event.title + "；奖励已发放或进入领取队列";
                });
    }

    private Event read(ResultSet row) throws java.sql.SQLException {
        return new Event(
                row.getString(1),
                row.getString(2),
                database.rewardDates().read(row, 3),
                database.rewardDates().read(row, 4),
                row.getInt(5),
                row.getString(6),
                row.getInt(7),
                row.getString(8),
                row.getString(9));
    }

    public record Event(
            String id,
            String title,
            LocalDate start,
            LocalDate end,
            int contribution,
            String itemId,
            int itemCount,
            String rewardKey,
            String rewardData) {}
}
