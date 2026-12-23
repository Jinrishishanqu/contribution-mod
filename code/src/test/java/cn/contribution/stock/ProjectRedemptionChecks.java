package cn.contribution.stock;

import static cn.contribution.account.AccountService.uuidBytes;

import cn.contribution.config.ServerConfig;
import cn.contribution.database.DatabaseService;
import cn.contribution.database.DatabaseState;
import cn.contribution.telemetry.Telemetry;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.UUID;
import java.util.concurrent.CompletionException;
import java.util.zip.ZipFile;

/** Isolated H2 test of the real migrations, cash ledger, claim, position history and export. */
public final class ProjectRedemptionChecks {
    private static final long ID = 77;
    private static final long CLOSE = 500_016;
    private static final UUID FIRST = new UUID(0, 1);
    private static final UUID PARTIAL = new UUID(0, 2);
    private static final UUID FULL = new UUID(0, 3);

    private ProjectRedemptionChecks() {}

    public static void run() throws Exception {
        check(!Telemetry.enabled(), "isolated telemetry session required");
        Path root = Files.createTempDirectory(Path.of("build"), "project-redemption-");
        var config = new ServerConfig();
        config.database.mode = "embedded";
        try (var db = new DatabaseService(config, root.resolve("db"))) {
            check(db.start().join() == DatabaseState.AVAILABLE, "project database migration");
            db.transaction(
                            c -> {
                                seed(c);
                                return null;
                            })
                    .join();
            var stocks = new StockService(db, config);
            Telemetry.start(root.resolve("observations"), "test", "test", true);
            try {
                rollback(db);
                db.transaction(
                                c -> {
                                    ProjectRedemption.clear(c, ID, CLOSE, 32, 8);
                                    // The surrounding lifecycle owns listing status and keeps
                                    // company metadata.
                                    expect(
                                            c,
                                            "SELECT COUNT(*) FROM stock_listing WHERE stock_id=77"
                                                    + " AND status='ACTIVE'",
                                            1);
                                    update(
                                            c,
                                            "UPDATE stock_listing SET"
                                                    + " status='DELISTED',delisted_day=? WHERE"
                                                    + " stock_id=77",
                                            CLOSE / 24);
                                    update(
                                            c,
                                            "UPDATE stock_daily_price SET status='DELISTED' WHERE"
                                                    + " stock_id=77");
                                    update(
                                            c,
                                            "UPDATE stock_project SET phase='CLOSED' WHERE"
                                                    + " stock_id=77");
                                    return null;
                                })
                        .join();
                db.transaction(
                                c -> {
                                    ProjectRedemption.clear(c, ID, CLOSE, 32, 8);
                                    ProjectRedemption.clear(c, ID, CLOSE, 32, 0);
                                    verify(c);
                                    return null;
                                })
                        .join();
                profit(stocks, FIRST, -2);
                profit(stocks, PARTIAL, -4);
                profit(stocks, FULL, -2);
                db.transaction(
                                c -> {
                                    update(
                                            c,
                                            "UPDATE contribution_account SET balance=0 WHERE"
                                                    + " player_uuid=?",
                                            PARTIAL);
                                    return null;
                                })
                        .join();
                UUID request = UUID.randomUUID();
                stocks.claim(PARTIAL, request).join();
                stocks.claim(PARTIAL, request).join();
                db.transaction(
                                c -> {
                                    expect(
                                            c,
                                            "SELECT balance FROM contribution_account WHERE"
                                                    + " player_uuid=?",
                                            94,
                                            PARTIAL);
                                    expect(
                                            c,
                                            "SELECT amount-claimed FROM stock_refund WHERE"
                                                    + " player_uuid=?",
                                            0,
                                            PARTIAL);
                                    expect(
                                            c,
                                            "SELECT SUM(total_income) FROM contribution_account",
                                            21);
                                    return null;
                                })
                        .join();
                profit(stocks, PARTIAL, -4);
                verifyExport(Telemetry.export().join());
            } finally {
                Telemetry.stop();
            }
        }
    }

    private static void seed(Connection c) throws SQLException {
        update(c, "INSERT INTO company_clock (singleton_id,epoch_hour) VALUES (1,?)", CLOSE);
        update(
                c,
                "INSERT INTO stock_listing"
                    + " (stock_id,item_id,item_name,industry_id,listed_day,initial_price,price,high_price,low_price,wave_base,ou_noise,status,last_price_day)"
                    + " VALUES"
                    + " (77,'minecraft:brick','测试项目','contribution:construction_landscaping',"
                    + "?,32,34,34,32,0,0,'ACTIVE',?)",
                CLOSE / 24 - 14,
                CLOSE / 24);
        update(
                c,
                "INSERT INTO stock_company (stock_id,company_key,fair,supply,business)"
                        + " VALUES (77,'project_77',32,8,'测试')");
        update(
                c,
                "INSERT INTO stock_project (notice_hour,project_key,stock_id,close_hour,phase)"
                        + " VALUES (?,'project_77',77,?,'RETIRING')",
                CLOSE - 336,
                CLOSE);
        update(
                c,
                "INSERT INTO stock_daily_price (stock_id,game_day,price,status) VALUES"
                        + " (77,?,34,'ACTIVE')",
                CLOSE / 24);
        account(c, FIRST, "ProjectOne", 10, 4, 0);
        account(c, PARTIAL, "ProjectTwo", Integer.MAX_VALUE - 10, 3, 3);
        account(c, FULL, "ProjectFull", Integer.MAX_VALUE, 1, 1);
        update(
                c,
                "INSERT INTO stock_position"
                        + " (player_uuid,stock_id,quantity,bought_day,bought_quantity) VALUES"
                        + " (?,77,0,?,0)",
                UUID.randomUUID(),
                CLOSE);
        update(
                c,
                "INSERT INTO stock_refund (player_uuid,stock_id,amount,claimed) VALUES (?,77,12,3)",
                PARTIAL);
        // One prior sale in the same hour must not collide with automatic liquidation.
        trade(c, FIRST, true, 5, 161, 0, CLOSE - 1);
        trade(c, FIRST, false, 1, 33, 1, CLOSE);
        trade(c, PARTIAL, true, 3, 99, 0, CLOSE);
        trade(c, FULL, true, 1, 33, 0, CLOSE);
    }

    private static void account(
            Connection c, UUID owner, String name, int balance, int shares, int locked)
            throws SQLException {
        update(
                c,
                "INSERT INTO contribution_account"
                    + " (player_uuid,player_name,player_name_normalized,balance,total_income,created_at,updated_at)"
                    + " VALUES (?,?,?,?,7,CURRENT_TIMESTAMP(6),CURRENT_TIMESTAMP(6))",
                owner,
                name,
                name.toLowerCase(java.util.Locale.ROOT),
                balance);
        update(
                c,
                "INSERT INTO stock_position"
                    + " (player_uuid,stock_id,quantity,bought_day,bought_quantity,eligible) VALUES"
                    + " (?,77,?,?,?,?)",
                owner,
                shares,
                CLOSE,
                locked,
                shares - locked);
    }

    private static void trade(
            Connection c, UUID player, boolean buy, int size, int gross, int fee, long hour)
            throws SQLException {
        update(
                c,
                "INSERT INTO stock_trade"
                        + " (trade_id,idempotency_id,request_hash,player_uuid,stock_id,"
                        + "game_day,side,quantity,price,gross,fee,account_delta,created_at) VALUES"
                        + " (?,?,?,?,77,?,?,?,32,?,?,?,CURRENT_TIMESTAMP(6) - INTERVAL '"
                        + (hour == CLOSE ? "1" : "2")
                        + "' MINUTE)",
                UUID.randomUUID(),
                UUID.randomUUID(),
                new byte[32],
                player,
                hour,
                buy ? "BUY" : "SELL",
                size,
                gross,
                fee,
                buy ? -gross : gross - fee);
    }

    private static void rollback(DatabaseService db) {
        var forced = new IllegalStateException("force project rollback");
        try {
            db.transaction(
                            c -> {
                                ProjectRedemption.clear(c, ID, CLOSE, 32, 8);
                                throw forced;
                            })
                    .join();
            throw new AssertionError("redemption committed unexpectedly");
        } catch (CompletionException expected) {
            Throwable cause = expected;
            while (cause.getCause() != null) cause = cause.getCause();
            check(cause == forced, "unexpected failure before rollback");
        }
        db.transaction(
                        c -> {
                            expect(c, "SELECT supply FROM stock_company WHERE stock_id=77", 8);
                            expect(
                                    c,
                                    "SELECT SUM(quantity) FROM stock_position WHERE stock_id=77",
                                    8);
                            expect(c, "SELECT COUNT(*) FROM stock_trade WHERE side='EXIT'", 0);
                            expect(c, "SELECT COUNT(*) FROM contribution_transaction", 0);
                            expect(c, "SELECT COUNT(*) FROM stock_notice", 0);
                            expect(
                                    c,
                                    "SELECT balance FROM contribution_account WHERE player_uuid=?",
                                    10,
                                    FIRST);
                            expect(
                                    c,
                                    "SELECT amount-claimed FROM stock_refund WHERE player_uuid=?",
                                    9,
                                    PARTIAL);
                            update(c, "UPDATE stock_company SET supply=9 WHERE stock_id=77");
                            try {
                                ProjectRedemption.clear(c, ID, CLOSE, 32, 9);
                                throw new AssertionError("inconsistent supply accepted");
                            } catch (SQLException mismatch) {
                                check(
                                        mismatch.getMessage().contains("supply"),
                                        "unexpected supply error");
                            }
                            update(c, "UPDATE stock_company SET supply=8 WHERE stock_id=77");
                            return null;
                        })
                .join();
    }

    private static void verify(Connection c) throws SQLException {
        expect(c, "SELECT COUNT(*) FROM stock_position WHERE stock_id=77", 0);
        expect(c, "SELECT supply FROM stock_company WHERE stock_id=77", 0);
        expect(c, "SELECT COUNT(*) FROM stock_project WHERE stock_id=77 AND phase='CLOSED'", 1);
        expect(c, "SELECT price FROM stock_listing WHERE stock_id=77", 34);
        expect(c, "SELECT COUNT(*) FROM stock_trade WHERE side='EXIT'", 3);
        expect(c, "SELECT COUNT(*) FROM stock_trade WHERE side='SELL'", 1);
        // Reverse-curve gross is 260, never the displayed quote times supply (272).
        // Floors of the 4:3:1 shares pay 130 + 97 + 32. One point remains undistributed.
        expect(c, "SELECT SUM(gross) FROM stock_trade WHERE side='EXIT'", 259);
        expect(c, "SELECT SUM(fee) FROM stock_trade WHERE side='EXIT'", 6);
        expect(c, "SELECT SUM(account_delta) FROM stock_trade WHERE side='EXIT'", 253);
        expect(c, "SELECT balance FROM contribution_account WHERE player_uuid=?", 137, FIRST);
        expect(
                c,
                "SELECT balance FROM contribution_account WHERE player_uuid=?",
                Integer.MAX_VALUE,
                PARTIAL);
        expect(
                c,
                "SELECT balance FROM contribution_account WHERE player_uuid=?",
                Integer.MAX_VALUE,
                FULL);
        expect(c, "SELECT SUM(total_income) FROM contribution_account", 21);
        expect(c, "SELECT COUNT(*) FROM contribution_transaction", 2);
        expect(
                c,
                "SELECT SUM(amount) FROM contribution_transaction WHERE income_delta=0 AND"
                        + " type='REFUND'",
                137);
        expect(c, "SELECT amount FROM stock_refund WHERE player_uuid=?", 97, PARTIAL);
        expect(c, "SELECT claimed FROM stock_refund WHERE player_uuid=?", 3, PARTIAL);
        expect(c, "SELECT amount-claimed FROM stock_refund WHERE player_uuid=?", 31, FULL);
        expect(
                c,
                "SELECT COUNT(*) FROM stock_notice WHERE kind='PROJECT_EXIT' AND delivered_at IS"
                        + " NULL",
                3);
        expect(c, "SELECT COUNT(*) FROM stock_notice WHERE message LIKE '%/stock claim%'", 2);
        check(StockTrading.remaining(c, PARTIAL) == 201, "redemption restored rolling buy quota");
    }

    private static void profit(StockService stocks, UUID owner, long expected) {
        var position = stocks.detail(owner, Long.toString(ID), 7).join().position();
        check(
                position.quantity() == 0
                        && position.costBasis() == 0
                        && position.realizedProfit() == expected,
                "realized profit after redemption");
    }

    private static void verifyExport(Path archive) throws Exception {
        int count = 0, wallet = 0, paid = 0, pending = 0, fees = 0;
        try (var zip = new ZipFile(archive.toFile())) {
            for (var file :
                    zip.stream()
                            .filter(
                                    e ->
                                            e.getName().startsWith("events/")
                                                    && e.getName().endsWith(".jsonl"))
                            .toList()) {
                try (var input =
                        new BufferedReader(
                                new InputStreamReader(
                                        zip.getInputStream(file), StandardCharsets.UTF_8))) {
                    for (String line; (line = input.readLine()) != null; ) {
                        JsonObject event = JsonParser.parseString(line).getAsJsonObject();
                        String kind = event.get("kind").getAsString();
                        if ("project_redemption".equals(kind)) {
                            count++;
                            paid += event.get("paid").getAsInt();
                            pending += event.get("pending").getAsInt();
                            fees += event.get("fee").getAsInt();
                        } else if ("wallet".equals(kind)) {
                            check(
                                    "STOCK_REFUND".equals(event.get("flow").getAsString()),
                                    "unexpected wallet flow");
                            wallet += event.get("delta").getAsInt();
                        }
                    }
                }
            }
        }
        check(
                count == 3 && paid == 137 && pending == 116 && fees == 6,
                "redemption log duplicated");
        check(wallet == 231, "wallet must contain immediate payments plus one real claim");
    }

    private static void bind(PreparedStatement statement, Object... parameters)
            throws SQLException {
        for (int i = 0; i < parameters.length; i++) {
            if (parameters[i] instanceof UUID id) statement.setBytes(i + 1, uuidBytes(id));
            else statement.setObject(i + 1, parameters[i]);
        }
    }

    private static void update(Connection c, String sql, Object... args) throws SQLException {
        try (var q = c.prepareStatement(sql)) {
            bind(q, args);
            q.executeUpdate();
        }
    }

    private static long number(Connection c, String sql, Object... args) throws SQLException {
        try (var q = c.prepareStatement(sql)) {
            bind(q, args);
            try (var rows = q.executeQuery()) {
                check(rows.next(), sql);
                return rows.getLong(1);
            }
        }
    }

    private static void expect(Connection c, String sql, long expected, Object... args)
            throws SQLException {
        long actual = number(c, sql, args);
        check(expected == actual, sql + " expected " + expected + " got " + actual);
    }

    private static void check(boolean pass, String message) {
        if (!pass) throw new AssertionError(message);
    }
}
