package cn.contribution.stock;

import cn.contribution.account.AccountService;
import cn.contribution.config.ServerConfig;
import cn.contribution.database.*;

import java.nio.file.*;
import java.sql.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;

public final class InsightChecks {
    private static void check(boolean b, String label) {
        if (!b) throw new AssertionError(label);
    }

    public static void main(String[] args) throws Exception {
        var cfg = new ServerConfig();
        cfg.database.mode = "embedded";
        cfg.databaseThreads = 3;
        var file = Files.createTempDirectory(Path.of("build"), "insights-").resolve("contribution");
        var id = UUID.randomUUID();
        try (var db = new DatabaseService(cfg, file)) {
            check(db.start().join() == DatabaseState.AVAILABLE, "startup");
            var accounts = new AccountService(db, cfg.serverId);
            accounts.registerPlayer(id, "Holder").join();
            var main = new MarketInsights(db);
            var other = new MarketInsights(db);
            long start =
                    db.transaction(
                                    c -> {
                                        long now = CompanyMarket.now(c);
                                        CompanyLedger.refresh(c, now);
                                        return now;
                                    })
                            .join();
            var open = main.news(id).join();
            check(open.quotes().size() == 10, "regular companies");
            var item =
                    open.quotes().stream()
                            .filter(f -> f.key().equals("sky"))
                            .findFirst()
                            .orElseThrow();
            long stock = item.id();
            check(main.pin(id, stock).join().contains("尚未"), "unearned badge");
            var contest = main.contest(id, false).join();
            check(!contest.options().isEmpty(), "contest opens");
            main.enter(id, stock, contest.week() - 168, item.fair()).join();
            check(other.contest(id, false).join().mine() == null, "old week rejected");
            CompletableFuture.allOf(
                            main.enter(id, stock, contest.week(), item.fair()),
                            other.enter(id, stock, contest.week(), item.fair()))
                    .join();
            check(other.contest(id, false).join().standings().size() == 1, "one entry");
            check(
                    other.news(id).join().quotes().equals(open.quotes()),
                    "paper contest cannot move supply");
            main.watch(id, stock, false, 1, item.price()).join();
            check(!other.report(id, stock).join().quote().watching(), "threshold already met");
            main.watch(id, stock, false, 1, item.price() + 1).join();
            check(other.report(id, stock).join().quote().direction() == 1, "shared watch");
            db.transaction(
                            c -> {
                                CompanyMarket.changeSupply(c, stock, 4, start);
                                CompanyMarket.changeSupply(c, stock, -4, start);
                                CompanyMarket.changeSupply(c, stock, 4, start);
                                try (var q =
                                                c.prepareStatement(
                                                        "SELECT COUNT(*) FROM stock_notice WHERE"
                                                                + " kind='WATCH_UP'");
                                        var r = q.executeQuery()) {
                                    r.next();
                                    check(r.getInt(1) == 1, "one notification");
                                }
                                try (var q =
                                        c.prepareStatement(
                                                "INSERT INTO"
                                                    + " stock_position(player_uuid,stock_id,quantity,bought_day,bought_quantity,eligible)"
                                                    + " VALUES(?,?,4,?,4,0)")) {
                                    q.setBytes(1, AccountService.uuidBytes(id));
                                    q.setLong(2, stock);
                                    q.setLong(3, start);
                                    q.executeUpdate();
                                }
                                work(c, start, id, 20000);
                                CompanyLedger.refresh(c, start + 1);
                                work(c, start + 1, id, 20000);
                                CompanyLedger.refresh(c, start + 2);
                                return null;
                            })
                    .join();
            var report = main.report(id, stock).join();
            check(
                    report.quote().direction() == 0 && report.quote().watching(),
                    "first touch resets alert");
            check(
                    report.current().work() + report.last().work() == 2000,
                    "actual closed work, no double counting");
            check(main.record(id).join().trades() == 0, "contest adds no trades");
            db.transaction(
                            c -> {
                                checkReturns(c, id, stock, start, report.quote().price());
                                return null;
                            })
                    .join();
            db.transaction(
                            c -> {
                                long boundary = contest.week() + 168;
                                if (start + 2 < boundary) CompanyLedger.refresh(c, boundary);
                                CompanyLedger.refresh(c, boundary + 168);
                                return null;
                            })
                    .join();
            check(main.album(id, null, 1).join().tickets().size() == 1, "holder badge");
            check(
                    main.album(UUID.randomUUID(), "Holder", 1).join().tickets().isEmpty(),
                    "album privacy");
            check(other.contest(id, false).join().mine() == null, "new season");
            check(
                    db.transaction(
                                    c -> {
                                        try (var q =
                                                        c.prepareStatement(
                                                                "SELECT close_price FROM"
                                                                        + " market_contest");
                                                var r = q.executeQuery()) {
                                            return r.next() && r.getInt(1) > 0 && !r.next();
                                        }
                                    })
                            .join(),
                    "settled once");
            main.pin(id, stock).join();
            check(
                    db.transaction(c -> MarketInsights.display(c, id))
                            .join()
                            .name()
                            .equals(item.name()),
                    "earned public badge");
            main.pin(id, 0).join();
            check(
                    db.transaction(c -> MarketInsights.display(c, id)).join() == null,
                    "hidden badge");
            other.watch(id, stock, true, 0, 0).join();
            check(!main.report(id, stock).join().quote().watching(), "unwatch");
            check(
                    main.enter(id, stock, contest.week(), item.fair()).join().contains("刷新"),
                    "clock stale");
        }
        System.out.println("INSIGHTS_PASS");
    }

    private static void checkReturns(Connection c, UUID id, long stock, long hour, int mark)
            throws SQLException {
        // Two purchases cost 86 after fees. The two sales release 43 and 21 of that basis.
        int[][] trades = {{2, 20, -41}, {2, 22, -45}, {2, 30, 59}, {1, 10, 9}};
        try (var q =
                c.prepareStatement(
                        "INSERT INTO stock_trade (trade_id,idempotency_id,request_hash,player_uuid,"
                            + "stock_id,game_day,side,quantity,price,gross,fee,account_delta,created_at)"
                            + " VALUES(?,?,?,?,?,?,?,?,?,?,1,?,CURRENT_TIMESTAMP(6))")) {
            for (int i = 0; i < trades.length; i++) {
                var t = trades[i];
                q.setBytes(1, AccountService.uuidBytes(UUID.randomUUID()));
                q.setBytes(2, AccountService.uuidBytes(UUID.randomUUID()));
                q.setBytes(3, new byte[32]);
                q.setBytes(4, AccountService.uuidBytes(id));
                q.setLong(5, stock);
                q.setLong(6, hour - 24L * (trades.length - i));
                q.setString(7, t[2] < 0 ? "BUY" : "SELL");
                q.setInt(8, t[0]);
                q.setInt(9, t[1]);
                q.setInt(10, t[0] * t[1]);
                q.setInt(11, t[2]);
                q.executeUpdate();
            }
        }
        var record = InvestmentRecord.load(c, id);
        var detailed = InvestmentReport.load(c, id, 1);
        check(
                detailed.mismatches() == 4
                        && detailed.invested() == 86
                        && detailed.returned() == 68
                        && detailed.realized() == 4
                        && detailed.floating() == mark - 22
                        && detailed.fees() == 4
                        && detailed.worstLoss() == -12
                        && detailed.replay().size() == 4,
                "partial sales, missing wallet records and weighted costs");
        check(
                record.realized() == 4 && record.fees() == 4 && record.floating() == mark - 22,
                "weighted cost after fees");
        check(
                record.drawdown() == 12
                        && record.curve().equals(List.of(0L, 0L, 16L, 4L))
                        && record.history().size() == 4,
                "realized curve and drawdown");

        // Cross the six-entry history boundary twice. Only the newest formatted trades
        // survive, but the first four trades must still affect basis and realized gains.
        try (var q =
                c.prepareStatement(
                        "INSERT INTO stock_trade (trade_id,idempotency_id,request_hash,player_uuid,"
                            + "stock_id,game_day,side,quantity,price,gross,fee,account_delta,created_at)"
                            + " VALUES(?,?,?,?,?,?,'BUY',1,?,?,0,?,CURRENT_TIMESTAMP(6))")) {
            q.setBytes(3, new byte[32]);
            q.setBytes(4, AccountService.uuidBytes(id));
            q.setLong(5, stock);
            for (int i = 0; i < 12; i++) {
                q.setBytes(1, AccountService.uuidBytes(UUID.randomUUID()));
                q.setBytes(2, AccountService.uuidBytes(UUID.randomUUID()));
                q.setLong(6, hour + 24L * i);
                q.setInt(7, 30 + i);
                q.setInt(8, 30 + i);
                q.setInt(9, -30 - i);
                q.addBatch();
            }
            q.executeBatch();
        }
        var extended = InvestmentRecord.load(c, id);
        check(
                extended.history().size() == 6
                        && extended.trades() == 16
                        && extended.curve().size() == 14
                        && extended.drawdown() == 12
                        && extended.realized() == 4
                        && extended.floating() == 13L * mark - 448,
                "long history keeps weighted basis, returns and bounded curve");
        for (int i = 0; i < 6; i++) {
            String expected =
                    java.time.LocalDate.ofEpochDay(hour / 24 + 11 - i)
                            + " · 天际建筑 买入1 股 · -"
                            + (41 - i);
            check(extended.history().get(i).equals(expected), "latest six trades in reverse order");
        }
    }

    private static void work(Connection c, long hour, UUID player, long amount)
            throws SQLException {
        try (var q =
                c.prepareStatement(
                        "INSERT INTO company_work(epoch_hour,company_key,player_uuid,units)"
                                + " VALUES(?,'sky',?,?)")) {
            q.setLong(1, hour);
            q.setBytes(2, AccountService.uuidBytes(player));
            q.setLong(3, amount);
            q.executeUpdate();
        }
    }
}
