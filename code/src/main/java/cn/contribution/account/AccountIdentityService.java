package cn.contribution.account;

import cn.contribution.database.DatabaseService;
import cn.contribution.industry.CompanyWork;
import cn.contribution.stock.CompanyMarket;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** Explicit, transactional identity repair. Never merges two nonempty accounts. */
public final class AccountIdentityService {
    private static final String[] OWNED_TABLES = {
        "contribution_transaction",
        "contribution_transaction_archive",
        "player_activity_stats",
        "player_industry_stats",
        "player_development_total",
        "monthly_build",
        "monthly_income",
        "monthly_preference",
        "player_bookmark",
        "player_decoration",
        "player_distance_remainder",
        "stock_position",
        "stock_trade",
        "stock_refund",
        "stock_batch_request",
        "player_development_reward",
        "player_activity_credit",
        "player_cosmetic",
        "player_title_grant",
        "player_title_equipment",
        "lottery_receipt",
        "community_ticket",
        "market_badge",
        "profile_pin",
        "market_watch",
        "market_contest",
        "verified_challenge_score",
        "verified_challenge_medal",
        "checkin_daily",
        "checkin_player",
        "checkin_event_claim",
        "reward_delivery",
        "shop_order",
        "stock_notice",
        "raid_order",
        "raid_stock",
        "raid_run",
        "raid_profile"
    };
    private final DatabaseService database;

    public AccountIdentityService(DatabaseService database) {
        this.database = database;
    }

    public CompletableFuture<String> create(UUID uuid, String name) {
        if (uuid == null || name == null || !name.matches("[A-Za-z0-9_]{3,16}"))
            return CompletableFuture.completedFuture("UUID 或玩家名称无效");
        if (isBotName(name)) return CompletableFuture.completedFuture("bot_ 前缀是假人，不创建贡献值账户");
        return database.transaction(
                connection -> {
                    Account old = account(connection, uuid, true);
                    if (old != null) return "账户已存在：" + old.name + "（" + uuid + "）";
                    try (PreparedStatement check =
                            connection.prepareStatement(
                                    "SELECT player_uuid FROM contribution_account WHERE"
                                            + " player_name_normalized = ? FOR UPDATE")) {
                        check.setString(1, name.toLowerCase(Locale.ROOT));
                        try (ResultSet rows = check.executeQuery()) {
                            if (rows.next())
                                return "该名称已属于 UUID "
                                        + AccountService.bytesUuid(rows.getBytes(1))
                                        + "；请先迁移账户";
                        }
                    }
                    try (PreparedStatement insert =
                            connection.prepareStatement(
                                    "INSERT INTO contribution_account (player_uuid, player_name,"
                                            + " player_name_normalized, balance, total_income,"
                                            + " created_at, updated_at) VALUES (?, ?, ?, 0, 0,"
                                            + " CURRENT_TIMESTAMP(6), CURRENT_TIMESTAMP(6))")) {
                        insert.setBytes(1, AccountService.uuidBytes(uuid));
                        insert.setString(2, name);
                        insert.setString(3, name.toLowerCase(Locale.ROOT));
                        insert.executeUpdate();
                    }
                    return "已创建空账户：" + name + "（" + uuid + "）";
                });
    }

    /** Preview only. Cleanup rechecks actual stored names under the market lock. */
    public CompletableFuture<Integer> countBotAccounts() {
        return database.transaction(
                connection -> {
                    try (var query =
                                    connection.prepareStatement(
                                            "SELECT COUNT(*) FROM contribution_account WHERE"
                                                    + " LEFT(player_name_normalized,4)='bot_'");
                            var rows = query.executeQuery()) {
                        rows.next();
                        return rows.getInt(1);
                    }
                });
    }

    public static boolean isBotName(String name) {
        return name != null && name.toLowerCase(Locale.ROOT).startsWith("bot_");
    }

    /**
     * Removes only accounts whose stored name still has the bot_ prefix, with their player-owned
     * rows.
     */
    public CompletableFuture<Integer> removeBotAccounts() {
        return database.transaction(
                connection -> {
                    boolean companies = lockMarket(connection);
                    cn.contribution.auction.AuctionService.lock(connection);
                    java.util.List<UUID> bots = new java.util.ArrayList<>();
                    try (PreparedStatement query =
                                    connection.prepareStatement(
                                            "SELECT player_uuid FROM contribution_account WHERE"
                                                + " LEFT(player_name_normalized, 4) = 'bot_' FOR"
                                                + " UPDATE");
                            ResultSet rows = query.executeQuery()) {
                        while (rows.next()) bots.add(AccountService.bytesUuid(rows.getBytes(1)));
                    }
                    int removed = 0;
                    for (UUID id : bots) {
                        byte[] uuid = AccountService.uuidBytes(id);
                        // An account rename must never strand another player's escrow.
                        if (deployed(connection, id)
                                || hasTasks(connection, id, true)
                                || hasCommunity(connection, id)
                                || cn.contribution.auction.AuctionService.hasIdentity(
                                        connection, id, false)) continue;
                        if (companies) CompanyMarket.removeBotSupply(connection, uuid);
                        for (String table : OWNED_TABLES)
                            try (PreparedStatement delete =
                                    connection.prepareStatement(
                                            "DELETE FROM " + table + " WHERE player_uuid = ?")) {
                                delete.setBytes(1, uuid);
                                delete.executeUpdate();
                            }
                        moveOpenWork(connection, id, null);
                        try (PreparedStatement delete =
                                connection.prepareStatement(
                                        "DELETE FROM contribution_account WHERE player_uuid = ? AND"
                                                + " LEFT(player_name_normalized, 4) = 'bot_'")) {
                            delete.setBytes(1, uuid);
                            removed += delete.executeUpdate();
                        }
                    }
                    return removed;
                });
    }

    public CompletableFuture<String> migrate(UUID source, UUID target) {
        if (source == null || target == null || source.equals(target))
            return CompletableFuture.completedFuture("源和目标 UUID 必须不同");
        return database.transaction(connection -> migrateLocked(connection, source, target));
    }

    /** The market, hour close and administrator paths share the same lock order. */
    private static boolean lockMarket(Connection connection) throws SQLException {
        try (var lock =
                        connection.prepareStatement(
                                "SELECT singleton_id FROM stock_market_state WHERE singleton_id=1"
                                        + " FOR UPDATE");
                var row = lock.executeQuery()) {
            if (!row.next()) throw new SQLException("Missing stock market state");
        }
        return CompanyWork.lockHour(connection) >= 0;
    }

    private static boolean hasCommunity(Connection connection, UUID player) throws SQLException {
        return cn.contribution.profile.ProfileService.hasIdentity(connection, player)
                || cn.contribution.landmark.LandmarkService.hasIdentity(connection, player)
                || cn.contribution.landmark.FacilityManualService.hasIdentity(connection, player)
                || cn.contribution.landmark.FacilityWorkService.hasIdentity(connection, player)
                || cn.contribution.mail.MailService.hasIdentity(connection, player)
                || cn.contribution.event.EventService.hasIdentity(connection, player);
    }

    private static String migrateLocked(Connection connection, UUID source, UUID target)
            throws SQLException {
        lockMarket(connection);
        cn.contribution.auction.AuctionService.lock(connection);
        // Lock in a consistent order across concurrent administrative operations.
        UUID first = source.compareTo(target) < 0 ? source : target;
        account(connection, first, true);
        account(connection, first.equals(source) ? target : source, true);
        Account old = account(connection, source, false);
        Account next = account(connection, target, false);
        if (old == null) return "源 UUID 没有账户；未做任何修改";
        if (next != null && (next.balance != 0 || next.income != 0)) return "目标账户已有余额或历史收入，禁止覆盖";
        if (deployed(connection, source)) return "请等玩家结束搜打撤行动再迁移";
        if (hasCommunity(connection, target)) return "目标 UUID 已有社区数据，禁止覆盖";
        if (hasTasks(connection, target, false)) return "目标 UUID 已有任务记录，禁止覆盖";
        if (cn.contribution.auction.AuctionService.hasIdentity(connection, target, false))
            return "目标 UUID 已有拍卖记录，禁止覆盖";
        for (String table : OWNED_TABLES)
            if (hasRows(connection, table, target)) return "目标 UUID 在 " + table + " 已有数据，禁止覆盖";
        String name = next == null ? old.name : next.name;
        if (next != null)
            try (PreparedStatement delete =
                    connection.prepareStatement(
                            "DELETE FROM contribution_account WHERE player_uuid = ?")) {
                delete.setBytes(1, AccountService.uuidBytes(target));
                delete.executeUpdate();
            }
        try (PreparedStatement update =
                connection.prepareStatement(
                        "UPDATE contribution_account SET player_uuid = ?, player_name = ?,"
                            + " player_name_normalized = ?, updated_at = CURRENT_TIMESTAMP(6) WHERE"
                            + " player_uuid = ?")) {
            update.setBytes(1, AccountService.uuidBytes(target));
            update.setString(2, name);
            update.setString(3, name.toLowerCase(Locale.ROOT));
            update.setBytes(4, AccountService.uuidBytes(source));
            update.executeUpdate();
        }
        for (String table : OWNED_TABLES)
            try (PreparedStatement update =
                    connection.prepareStatement(
                            "UPDATE " + table + " SET player_uuid = ? WHERE player_uuid = ?")) {
                update.setBytes(1, AccountService.uuidBytes(target));
                update.setBytes(2, AccountService.uuidBytes(source));
                update.executeUpdate();
            }
        moveTasks(connection, source, target, name);
        cn.contribution.profile.ProfileService.moveIdentity(connection, source, target);
        cn.contribution.landmark.LandmarkService.moveIdentity(connection, source, target);
        cn.contribution.landmark.FacilityManualService.moveIdentity(connection, source, target);
        cn.contribution.landmark.FacilityWorkService.moveIdentity(connection, source, target);
        cn.contribution.mail.MailService.moveIdentity(connection, source, target);
        cn.contribution.event.EventService.moveIdentity(connection, source, target);
        cn.contribution.auction.AuctionService.moveIdentity(connection, source, target, name);
        // player_activity_credit (including its support subtotal) moved as a single row above.
        // Only work may overlap, subject to the per-player limit in its own day or hour.
        moveOpenWork(connection, source, target);
        try (PreparedStatement update =
                connection.prepareStatement(
                        "UPDATE player_activity_stats SET player_name = ?, player_name_normalized ="
                                + " ? WHERE player_uuid = ?")) {
            update.setString(1, name);
            update.setString(2, name.toLowerCase(Locale.ROOT));
            update.setBytes(3, AccountService.uuidBytes(target));
            update.executeUpdate();
        }
        try (PreparedStatement audit =
                connection.prepareStatement(
                        "INSERT INTO account_uuid_migration (source_uuid, target_uuid, source_name,"
                                + " target_name, migrated_at) VALUES (?, ?, ?, ?,"
                                + " CURRENT_TIMESTAMP(6))")) {
            audit.setBytes(1, AccountService.uuidBytes(source));
            audit.setBytes(2, AccountService.uuidBytes(target));
            audit.setString(3, old.name);
            audit.setString(4, name);
            audit.executeUpdate();
        }
        return "已迁移 "
                + old.name
                + "（"
                + source
                + "）→ "
                + name
                + "（"
                + target
                + "）；余额、流水、统计、持仓和返还一并迁移";
    }

    private static boolean hasTasks(Connection c, UUID id, boolean unsettledOnly)
            throws SQLException {
        String state =
                unsettledOnly ? " AND (phase IN ('OPEN','TAKEN') OR payee_uuid IS NOT NULL)" : "";
        try (var query =
                c.prepareStatement(
                        "SELECT 1 FROM verified_task WHERE (publisher_uuid=? OR worker_uuid=?)"
                                + state
                                + " LIMIT 1 FOR UPDATE")) {
            query.setBytes(1, AccountService.uuidBytes(id));
            query.setBytes(2, AccountService.uuidBytes(id));
            try (var rows = query.executeQuery()) {
                return rows.next();
            }
        }
    }

    private static boolean deployed(Connection connection, UUID id) throws SQLException {
        try (var q =
                connection.prepareStatement(
                        "SELECT active_run FROM raid_profile WHERE player_uuid=? FOR UPDATE")) {
            q.setBytes(1, AccountService.uuidBytes(id));
            try (var row = q.executeQuery()) {
                return row.next() && row.getBytes(1) != null;
            }
        }
    }

    private static void moveTasks(Connection c, UUID from, UUID to, String name)
            throws SQLException {
        byte[] oldId = AccountService.uuidBytes(from), newId = AccountService.uuidBytes(to);
        try (var posted =
                        c.prepareStatement(
                                "UPDATE verified_task SET publisher_uuid=?,publisher_name=? WHERE"
                                        + " publisher_uuid=?");
                var worked =
                        c.prepareStatement(
                                "UPDATE verified_task SET"
                                        + " worker_uuid=?,worker_name=?,worker_slot=CASE WHEN"
                                        + " phase='TAKEN' THEN CAST(? AS BINARY(16)) ELSE NULL END"
                                        + " WHERE worker_uuid=?");
                var payments =
                        c.prepareStatement(
                                "UPDATE verified_task SET payee_uuid=? WHERE payee_uuid=?")) {
            posted.setBytes(1, newId);
            posted.setString(2, name);
            posted.setBytes(3, oldId);
            posted.executeUpdate();
            worked.setBytes(1, newId);
            worked.setString(2, name);
            worked.setBytes(3, newId);
            worked.setBytes(4, oldId);
            worked.executeUpdate();
            payments.setBytes(1, newId);
            payments.setBytes(2, oldId);
            payments.executeUpdate();
        }
    }

    private static void moveOpenWork(Connection connection, UUID source, UUID target)
            throws SQLException {
        moveWork(connection, source, target, "stock_work", "game_day,industry_id");
        moveWork(connection, source, target, "company_work", "epoch_hour,company_key");
    }

    /** Fixed table and column pairs from moveOpenWork; both use a cap of 20,000 units. */
    private static void moveWork(
            Connection connection, UUID source, UUID target, String table, String keys)
            throws SQLException {
        byte[] origin = AccountService.uuidBytes(source);
        if (target != null) {
            byte[] destination = AccountService.uuidBytes(target);
            try (var query =
                            connection.prepareStatement(
                                    "SELECT "
                                            + keys
                                            + ",units FROM "
                                            + table
                                            + " WHERE player_uuid=? ORDER BY "
                                            + keys
                                            + " FOR UPDATE");
                    var merge =
                            connection.prepareStatement(
                                    "INSERT INTO "
                                            + table
                                            + " ("
                                            + keys
                                            + ",player_uuid,units) VALUES"
                                            + " (?,?,?,?) ON DUPLICATE KEY UPDATE"
                                            + " units=LEAST(20000,units+VALUES(units))")) {
                query.setBytes(1, origin);
                try (var rows = query.executeQuery()) {
                    while (rows.next()) {
                        merge.setLong(1, rows.getLong(1));
                        merge.setString(2, rows.getString(2));
                        merge.setBytes(3, destination);
                        merge.setLong(4, rows.getLong(3));
                        merge.addBatch();
                    }
                }
                merge.executeBatch();
            }
        }
        try (var remove =
                connection.prepareStatement("DELETE FROM " + table + " WHERE player_uuid=?")) {
            remove.setBytes(1, origin);
            remove.executeUpdate();
        }
    }

    private static boolean hasRows(Connection connection, String table, UUID id)
            throws SQLException {
        try (PreparedStatement query =
                connection.prepareStatement(
                        "SELECT 1 FROM " + table + " WHERE player_uuid = ? LIMIT 1")) {
            query.setBytes(1, AccountService.uuidBytes(id));
            try (ResultSet rows = query.executeQuery()) {
                return rows.next();
            }
        }
    }

    private static Account account(Connection connection, UUID id, boolean lock)
            throws SQLException {
        try (PreparedStatement query =
                connection.prepareStatement(
                        "SELECT player_name, balance, total_income FROM contribution_account WHERE"
                                + " player_uuid = ?"
                                + (lock ? " FOR UPDATE" : ""))) {
            query.setBytes(1, AccountService.uuidBytes(id));
            try (ResultSet rows = query.executeQuery()) {
                return rows.next()
                        ? new Account(rows.getString(1), rows.getInt(2), rows.getInt(3))
                        : null;
            }
        }
    }

    private record Account(String name, int balance, int income) {}
}
