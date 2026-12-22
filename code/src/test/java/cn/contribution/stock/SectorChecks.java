package cn.contribution.stock;

import cn.contribution.account.AccountService;
import cn.contribution.database.DatabaseService;
import cn.contribution.industry.BuiltInIndustry;
import cn.contribution.industry.SectorActivity;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Random;
import java.util.UUID;

/** Same real transactions for H2 and MySQL, before the trading fixtures are loaded. */
final class SectorChecks {
    private static final BuiltInIndustry MINE = BuiltInIndustry.MINING_METALLURGY;
    private static final BuiltInIndustry BUILD = BuiltInIndustry.CONSTRUCTION_LANDSCAPING;
    private static final byte[] PLAYER = AccountService.uuidBytes(UUID.randomUUID());
    private static final byte[] OTHER = AccountService.uuidBytes(UUID.randomUUID());

    static void verify(DatabaseService db) {
        db.transaction(
                        c -> {
                            cn.contribution.industry.MarketWorkChecks.verify(c);
                            var clean = c.setSavepoint();
                            try (var insert =
                                    c.prepareStatement(
                                            "INSERT INTO player_activity_credit (player_uuid)"
                                                    + " VALUES (?)")) {
                                for (byte[] id : new byte[][] {PLAYER, OTHER}) {
                                    insert.setBytes(1, id);
                                    insert.executeUpdate();
                                }
                            }
                            check(
                                    StockSwanService.finishLegacy(c, 2000, new Random())
                                            == Long.MAX_VALUE,
                                    "no scheduled new events");
                            for (long day = 1; day <= 6; day++) {
                                work(c, day, BUILD, PLAYER, 2000);
                                if (day == 1) work(c, day, MINE, PLAYER, 1999);
                                SectorActivity.close(c, day);
                                var summary = StockSignal.board(c, day + 1).get(MINE.displayName());
                                check(
                                        summary.cold() == (day == 6) && summary.samples() == day,
                                        "warmup needs six active days");
                            }
                            check(
                                    StockSignal.read(c, 1).get(MINE) == 0,
                                    "first active day neutral");
                            check(
                                    !StockSignal.board(c, 7).get(BUILD.displayName()).cold(),
                                    "busy industry not subsidized");
                            work(c, 7, MINE, PLAYER, 1999);
                            SectorActivity.close(c, 7);
                            check(StockSignal.read(c, 7).isEmpty(), "sub-threshold day frozen");
                            check(
                                    StockSignal.board(c, 8).get(MINE.displayName()).cold(),
                                    "inactive day does not unlock or consume support");
                            check(value(c, PLAYER) == 0, "quiet day has no subsidy");
                            work(c, 9, MINE, PLAYER, 20000);
                            work(c, 9, MINE, OTHER, 2000);
                            var pending = c.setSavepoint();
                            SectorActivity.close(c, 9);
                            check(
                                    value(c, PLAYER) == 2000 && value(c, OTHER) == 500,
                                    "cap and partial award independent of shares");
                            c.rollback(pending);
                            check(
                                    value(c, PLAYER) == 0 && StockSignal.read(c, 9).isEmpty(),
                                    "rollback covers activity and subsidy");
                            SectorActivity.close(c, 9);
                            SectorActivity.close(c, 9);
                            check(
                                    value(c, PLAYER) == 2000 && value(c, OTHER) == 500,
                                    "retry cannot pay twice");
                            check(
                                    StockSignal.read(c, 9).get(MINE) > 0
                                            && StockSignal.read(c, 9).get(BUILD) < 0,
                                    "growth and decline");
                            var latest = StockSignal.board(c, 10).get(MINE.displayName());
                            check(
                                    latest.builders() == 2
                                            && latest.points() == 1100
                                            && latest.average() == 183
                                            && !latest.cold(),
                                    "award never feeds into tomorrow's work");
                            check(
                                    StockSignal.board(c, 8).get(MINE.displayName()).cold(),
                                    "no future data in catch-up");
                            check(
                                    StockSignal.read(c, 10).isEmpty(),
                                    "absent days do not carry forward a price signal");
                            try (var q = c.createStatement();
                                    var rows = q.executeQuery("SELECT COUNT(*) FROM stock_work")) {
                                check(
                                        rows.next() && rows.getInt(1) == 0,
                                        "working rows removed after close");
                            }
                            verifyPricing(c);
                            c.rollback(clean);
                            return null;
                        })
                .join();
    }

    private static void verifyPricing(Connection c) throws SQLException {
        StockSettlement.initialize(c, 7);
        for (long day = 7; day <= 9; day++) {
            try (var insert =
                    c.prepareStatement(
                            "INSERT INTO industry_daily (game_day,industry_id,daily_development,"
                                + "total_development,long_ema,short_ema,prosperity,config_version,config_hash,settled_at,prosperity_version)"
                                + " VALUES"
                                + " (?,?,999999,999999,3,3,9999,1,?,CURRENT_TIMESTAMP(6),2)")) {
                for (var industry : BuiltInIndustry.values()) {
                    insert.setLong(1, day);
                    insert.setString(2, "contribution:" + industry.path());
                    insert.setBytes(3, new byte[32]);
                    insert.addBatch();
                }
                insert.executeBatch();
            }
        }
        var noisy =
                new Random(7) {
                    @Override
                    public double nextGaussian() {
                        return 2;
                    }
                };
        StockSettlement.run(c, 8, noisy);
        StockSettlement.run(c, 9, noisy);
        try (var q = c.createStatement();
                var rows =
                        q.executeQuery(
                                "SELECT COUNT(*) FROM stock_listing WHERE price<>initial_price")) {
            check(
                    rows.next() && rows.getInt(1) == 0,
                    "machines and inactive days cannot change prices");
        }
        try (var q = c.createStatement()) {
            q.executeUpdate(
                    "UPDATE stock_listing SET"
                            + " initial_price=150,price=150,high_price=150,low_price=150");
            try (var insert =
                    c.prepareStatement(
                            "INSERT INTO stock_position"
                                    + " (player_uuid,stock_id,quantity,bought_day,bought_quantity)"
                                    + " SELECT ?, MIN(stock_id),1,7,1 FROM stock_listing")) {
                insert.setBytes(1, PLAYER);
                insert.executeUpdate();
            }
        }
        StockSettlement.run(c, 10, noisy);
        try (var q = c.createStatement();
                var rows =
                        q.executeQuery(
                                "SELECT COUNT(*) FROM stock_listing WHERE status='RETIRING'")) {
            check(rows.next() && rows.getInt(1) == 1, "one unheld legacy listing rotates");
        }
        try (var q = c.createStatement();
                var rows =
                        q.executeQuery(
                                "SELECT s.price,s.status FROM stock_listing s JOIN stock_position p"
                                        + " ON p.stock_id=s.stock_id")) {
            check(
                    rows.next() && rows.getInt(1) > 150 && "ACTIVE".equals(rows.getString(2)),
                    "held legacy stock repriced without forced rotation");
        }
        StockSettlement.run(c, 10, noisy);
        try (var q = c.createStatement();
                var rows =
                        q.executeQuery(
                                "SELECT COUNT(*) FROM stock_daily_price WHERE game_day=10")) {
            check(
                    rows.next() && rows.getInt(1) == 21,
                    "same-day replay keeps history and replacement unique");
        }
    }

    private static void work(
            Connection c, long day, BuiltInIndustry industry, byte[] who, long units)
            throws SQLException {
        try (var q =
                c.prepareStatement(
                        "INSERT INTO stock_work (game_day,industry_id,player_uuid,units) VALUES"
                                + " (?,?,?,?)")) {
            q.setLong(1, day);
            q.setString(2, "contribution:" + industry.path());
            q.setBytes(3, who);
            q.setLong(4, units);
            q.executeUpdate();
        }
    }

    private static long value(Connection c, byte[] who) throws SQLException {
        try (var q =
                c.prepareStatement(
                        "SELECT earned_units,support_units FROM player_activity_credit WHERE"
                                + " player_uuid=?")) {
            q.setBytes(1, who);
            try (var rows = q.executeQuery()) {
                check(
                        rows.next() && rows.getLong(1) == rows.getLong(2),
                        "bonus subtotal is included exactly once");
                return rows.getLong(1);
            }
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
