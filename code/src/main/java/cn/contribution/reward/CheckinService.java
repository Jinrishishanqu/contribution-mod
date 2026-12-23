package cn.contribution.reward;

import cn.contribution.account.AccountService;
import cn.contribution.account.EconomyLedger;
import cn.contribution.config.ServerConfig;
import cn.contribution.database.DatabaseService;
import cn.contribution.telemetry.Telemetry;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** Real-clock playtime is aggregated in memory, then written off-thread once a minute. */
public final class CheckinService {
    private final DatabaseService database;
    private final ServerConfig config;
    private final ZoneId zone;
    private final OnlineTimeAccumulator onlineTime;
    private Map<Key, Integer> pending = new HashMap<>();
    private long lastSampleMs = Long.MIN_VALUE;
    private CompletableFuture<java.util.List<UUID>> inFlight;
    private Map<Key, Integer> submitted;

    public CheckinService(DatabaseService database, ServerConfig config) {
        this.database = database;
        this.config = config;
        this.zone = ZoneId.of(config.rewards.timeZone);
        this.onlineTime = new OnlineTimeAccumulator(zone);
    }

    public void tick(MinecraftServer server) {
        if (server.getTickCount() % 20 != 0) return;
        long now = System.currentTimeMillis();
        if (!sampleDue(now)) return;
        sample(server, now);
        flush(server);
    }

    // The sampling clock owns the cadence. Timing it from an asynchronous completion
    // instead would skip the next minute every time the write took a few milliseconds.
    boolean sampleDue(long now) {
        if (lastSampleMs != Long.MIN_VALUE && now >= lastSampleMs && now - lastSampleMs < 60_000L)
            return false;
        lastSampleMs = now;
        return true;
    }

    private void sample(MinecraftServer server, long now) {
        var players = new java.util.HashSet<UUID>();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (!cn.contribution.account.AccountIdentityService.isBotName(
                    player.getGameProfile().name())) players.add(player.getUUID());
        }
        onlineTime.sample(players, now).forEach(this::accrue);
    }

    private void accrue(OnlineTimeAccumulator.Key key, int seconds) {
        pending.merge(new Key(key.player(), key.day()), seconds, Integer::sum);
    }

    public void joined(UUID player) {
        onlineTime.joined(player, System.currentTimeMillis());
    }

    public void left(UUID player) {
        onlineTime.left(player, System.currentTimeMillis()).forEach(this::accrue);
    }

    private Map<Key, Integer> takePending() {
        var batch = pending;
        pending = new HashMap<>();
        return batch;
    }

    CompletableFuture<java.util.List<UUID>> persist(Map<Key, Integer> batch) {
        return database.transaction(
                connection -> {
                    RewardConfigGuard.require(connection, config);
                    // Recovery can span midnight. Always advance a player's cycle in day order
                    // and acquire locks in the same order on every server.
                    var keys = new java.util.ArrayList<>(batch.keySet());
                    keys.sort(java.util.Comparator.comparing(Key::player).thenComparing(Key::day));
                    var awarded = new java.util.ArrayList<UUID>();
                    for (Key key : keys) {
                        if (process(connection, key, batch.get(key))) awarded.add(key.player());
                    }
                    return awarded;
                });
    }

    public void flush(MinecraftServer server) {
        if (pending.isEmpty() || inFlight != null) return;
        var batch = takePending();
        var task = persist(batch);
        inFlight = task;
        submitted = batch;
        task.whenComplete(
                (awarded, error) ->
                        server.execute(
                                () -> {
                                    if (inFlight != task) return; // shutdown took ownership
                                    inFlight = null;
                                    submitted = null;
                                    if (error != null) {
                                        batch.forEach(
                                                (key, seconds) ->
                                                        pending.merge(key, seconds, Integer::sum));
                                        return;
                                    }
                                    for (UUID id : awarded) {
                                        ServerPlayer player = server.getPlayerList().getPlayer(id);
                                        if (player != null)
                                            player.sendSystemMessage(
                                                    net.minecraft.network.chat.Component.literal(
                                                            "在线签到成功，奖励已发放"));
                                    }
                                }));
    }

    public void shutdown(MinecraftServer server) {
        sample(server, System.currentTimeMillis());
        var previous = inFlight;
        inFlight = null;
        if (previous != null) {
            try {
                previous.join();
            } catch (java.util.concurrent.CompletionException failure) {
                // The server-thread completion won't run while stopping. Requeue
                // exactly as the normal failure callback would for the final flush.
                submitted.forEach((key, seconds) -> pending.merge(key, seconds, Integer::sum));
            } finally {
                submitted = null;
            }
        }
        if (!pending.isEmpty()) persist(takePending()).join();
    }

    boolean process(Connection connection, Key key, int increment) throws SQLException {
        byte[] uuid = AccountService.uuidBytes(key.player());
        try (PreparedStatement create =
                connection.prepareStatement(
                        "INSERT IGNORE INTO checkin_daily (player_uuid, calendar_day,"
                                + " online_seconds) VALUES (?, ?, 0)")) {
            create.setBytes(1, uuid);
            create.setObject(2, database.rewardDates().store(key.day()));
            create.executeUpdate();
        }
        int seconds;
        boolean claimed;
        try (PreparedStatement lock =
                connection.prepareStatement(
                        "SELECT online_seconds, claimed_at FROM checkin_daily WHERE player_uuid = ?"
                                + " AND calendar_day = ? FOR UPDATE")) {
            lock.setBytes(1, uuid);
            lock.setObject(2, database.rewardDates().store(key.day()));
            try (ResultSet row = lock.executeQuery()) {
                row.next();
                seconds = row.getInt(1);
                claimed = row.getTimestamp(2) != null;
            }
        }
        int updated = (int) Math.min(86_400L, (long) seconds + increment);
        try (PreparedStatement update =
                connection.prepareStatement(
                        "UPDATE checkin_daily SET online_seconds = ? WHERE player_uuid = ? AND"
                                + " calendar_day = ?")) {
            update.setInt(1, updated);
            update.setBytes(2, uuid);
            update.setObject(3, database.rewardDates().store(key.day()));
            update.executeUpdate();
        }
        if (updated > seconds && Telemetry.enabled()) {
            Telemetry.committed(
                    "online_time",
                    key.player(),
                    "calendar_day",
                    key.day().toString(),
                    "seconds",
                    updated - seconds,
                    "total_seconds",
                    updated,
                    "required_seconds",
                    config.rewards.dailyRequiredSeconds);
        }
        if (claimed || updated < config.rewards.dailyRequiredSeconds) return false;
        try (PreparedStatement create =
                connection.prepareStatement(
                        "INSERT IGNORE INTO checkin_player (player_uuid, cycle_day, updated_at)"
                                + " VALUES (?, 0, CURRENT_TIMESTAMP(6))")) {
            create.setBytes(1, uuid);
            create.executeUpdate();
        }
        LocalDate previous;
        int cycle;
        try (PreparedStatement lock =
                connection.prepareStatement(
                        "SELECT last_claim_day, cycle_day FROM checkin_player WHERE player_uuid = ?"
                                + " FOR UPDATE")) {
            lock.setBytes(1, uuid);
            try (ResultSet row = lock.executeQuery()) {
                row.next();
                previous = database.rewardDates().read(row, 1);
                cycle = row.getInt(2);
            }
        }
        if (previous != null && !previous.isBefore(key.day())) return false;
        int nextCycle =
                previous != null && previous.plusDays(1).equals(key.day())
                        ? cycle % config.rewards.dailyCycleRewards.length + 1
                        : 1;
        int reward = config.rewards.dailyCycleRewards[nextCycle - 1];
        if (reward > 0) {
            EconomyLedger.Result paid =
                    EconomyLedger.change(
                            connection,
                            key.player(),
                            reward,
                            true,
                            "CHECK_IN",
                            "contribution:daily_checkin",
                            "每日签到第 " + nextCycle + " 天",
                            config.serverId,
                            UUID.randomUUID());
            if (!paid.success()) return false;
        }
        try (PreparedStatement update =
                connection.prepareStatement(
                        "UPDATE checkin_player SET last_claim_day = ?, cycle_day = ?, updated_at ="
                                + " CURRENT_TIMESTAMP(6) WHERE player_uuid = ?")) {
            update.setObject(1, database.rewardDates().store(key.day()));
            update.setInt(2, nextCycle);
            update.setBytes(3, uuid);
            update.executeUpdate();
        }
        try (PreparedStatement update =
                connection.prepareStatement(
                        "UPDATE checkin_daily SET claimed_at = CURRENT_TIMESTAMP(6) WHERE"
                                + " player_uuid = ? AND calendar_day = ?")) {
            update.setBytes(1, uuid);
            update.setObject(2, database.rewardDates().store(key.day()));
            update.executeUpdate();
        }
        if (Telemetry.enabled()) {
            Telemetry.committed(
                    "daily_checkin",
                    key.player(),
                    "calendar_day",
                    key.day().toString(),
                    "cycle_day",
                    nextCycle,
                    "amount",
                    reward,
                    "total_seconds",
                    updated);
        }
        return true;
    }

    public CompletableFuture<String> status(UUID player) {
        LocalDate today = LocalDate.now(zone);
        return database.transaction(
                connection -> {
                    try (PreparedStatement query =
                            connection.prepareStatement(
                                    "SELECT online_seconds, claimed_at FROM checkin_daily WHERE"
                                            + " player_uuid = ? AND calendar_day = ?")) {
                        query.setBytes(1, AccountService.uuidBytes(player));
                        query.setObject(2, database.rewardDates().store(today));
                        try (ResultSet row = query.executeQuery()) {
                            if (!row.next())
                                return "今日尚未累计在线；满 "
                                        + config.rewards.dailyRequiredSeconds
                                        + " 秒自动签到";
                            return "今日在线 "
                                    + row.getInt(1)
                                    + "/"
                                    + config.rewards.dailyRequiredSeconds
                                    + " 秒，"
                                    + (row.getTimestamp(2) == null ? "尚未签到" : "已签到");
                        }
                    }
                });
    }

    public ZoneId zone() {
        return zone;
    }

    record Key(UUID player, LocalDate day) {}
}
