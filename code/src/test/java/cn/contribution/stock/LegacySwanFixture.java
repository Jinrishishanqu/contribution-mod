package cn.contribution.stock;

import cn.contribution.account.AccountIdentityService;
import cn.contribution.account.AccountService;
import cn.contribution.industry.BuiltInIndustry;
import cn.contribution.stock.StockSwanService.Player;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.UUID;

/** Builds pre-upgrade pending events solely for compatibility tests. */
final class LegacySwanFixture {
    private static final long WINDOW_TICKS = 4_000;

    private LegacySwanFixture() {}

    /**
     * Legacy event generation, only used to exercise pre-upgrade scenarios in integration checks.
     */
    static void advance(Connection connection, long clock, List<Player> online, Random random)
            throws SQLException {
        long day = accountingDay(clock);
        int time = (int) Math.floorMod(clock, 24_000);
        long nextDay;
        UUID active;
        try (PreparedStatement query =
                        connection.prepareStatement(
                                "SELECT next_start_day, active_event_id FROM stock_swan_schedule"
                                        + " WHERE singleton_id = 1 FOR UPDATE");
                ResultSet rows = query.executeQuery()) {
            if (!rows.next()) throw new SQLException("Missing stock swan schedule");
            nextDay = rows.getLong(1);
            byte[] bytes = rows.getBytes(2);
            active = bytes == null ? null : AccountService.bytesUuid(bytes);
        }
        if (active != null) {
            StockSwanService.finishLegacy(connection, clock, random);
            return;
        }
        if (nextDay < 0) {
            setSchedule(connection, day + 1, null);
            return;
        }
        if (day < nextDay) return;
        if (time >= 4_000) {
            setSchedule(connection, day + 1, null);
            return;
        }
        if (time < 2_000) return;
        List<Player> eligible =
                new ArrayList<>(
                        online.stream()
                                .filter(player -> !AccountIdentityService.isBotName(player.name()))
                                .distinct()
                                .toList());
        if (eligible.size() < 2) return;
        Collections.shuffle(eligible, random);
        Player player = eligible.get(0);
        Player second = eligible.get(1);
        List<BuiltInIndustry> choices = new ArrayList<>(List.of(BuiltInIndustry.values()));
        Collections.shuffle(choices, random);
        UUID id = UUID.randomUUID();
        try (PreparedStatement insert =
                connection.prepareStatement(
                        "INSERT INTO stock_swan_event (event_id, player_uuid, player_name,"
                                + " started_clock, deadline_clock, second_player_uuid,"
                                + " second_player_name, rule_version) VALUES (?, ?, ?, ?, ?, ?, ?,"
                                + " 2)")) {
            insert.setBytes(1, AccountService.uuidBytes(id));
            insert.setBytes(2, AccountService.uuidBytes(player.id()));
            insert.setString(3, player.name());
            insert.setLong(4, clock);
            insert.setLong(5, clock + WINDOW_TICKS);
            insert.setBytes(6, AccountService.uuidBytes(second.id()));
            insert.setString(7, second.name());
            insert.executeUpdate();
        }
        try (PreparedStatement insert =
                connection.prepareStatement(
                        "INSERT INTO stock_swan_candidate (event_id, industry_id,"
                            + " baseline_development, baseline_second_development) VALUES (?, ?, ?,"
                            + " ?)")) {
            for (int index = 0; index < 4; index++) {
                String industryId = id(choices.get(index));
                insert.setBytes(1, AccountService.uuidBytes(id));
                insert.setString(2, industryId);
                insert.setLong(3, development(connection, player.id(), industryId));
                insert.setLong(4, development(connection, second.id(), industryId));
                insert.addBatch();
            }
            insert.executeBatch();
        }
        setSchedule(connection, nextDay, id);
    }

    private static long development(Connection connection, UUID player, String industryId)
            throws SQLException {
        try (PreparedStatement query =
                connection.prepareStatement(
                        "SELECT development FROM player_industry_stats WHERE player_uuid = ? AND"
                                + " industry_id = ?")) {
            query.setBytes(1, AccountService.uuidBytes(player));
            query.setString(2, industryId);
            try (ResultSet rows = query.executeQuery()) {
                return rows.next() ? rows.getLong(1) : 0;
            }
        }
    }

    private static void setSchedule(Connection connection, long day, UUID active)
            throws SQLException {
        try (PreparedStatement update =
                connection.prepareStatement(
                        "UPDATE stock_swan_schedule SET next_start_day = ?, active_event_id = ?"
                                + " WHERE singleton_id = 1")) {
            update.setLong(1, day);
            if (active == null) update.setNull(2, java.sql.Types.BINARY);
            else update.setBytes(2, AccountService.uuidBytes(active));
            update.executeUpdate();
        }
    }

    private static long accountingDay(long clock) {
        return Math.max(0, Math.floorDiv(clock - 2_000, 24_000));
    }

    private static String id(BuiltInIndustry industry) {
        return "contribution:" + industry.path();
    }
}
