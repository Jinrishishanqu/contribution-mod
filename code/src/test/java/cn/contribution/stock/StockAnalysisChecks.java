package cn.contribution.stock;

import java.sql.*;
import java.time.LocalDate;
import java.util.*;

/** Uses the real migrated schema inside the H2/MySQL integration transaction. */
final class StockAnalysisChecks {
    private StockAnalysisChecks() {}

    static void run(Connection c, long start, long stock, long red) throws SQLException {
        var mark = c.setSavepoint();
        long day = start / 24;
        try (var q = c.createStatement()) {
            var id = UUID.randomUUID();
            check(
                    StockAnalysis.chart(c, id, stock, 30, 1).bars().getFirst().complete(),
                    "opening recorded");
            CompanyMarket.changeSupply(c, stock, 5, start);
            CompanyMarket.changeSupply(c, stock, -5, start);
            var bar = StockAnalysis.chart(c, id, stock, 7, 1).bars().getFirst();
            check(
                    bar.open() == 32
                            && bar.high() == 33
                            && bar.low() == 32
                            && bar.close() == 32
                            && bar.volume() == 0,
                    "intraday high survives supply reversal without fabricated fills");
            q.executeUpdate("DELETE FROM stock_candle WHERE stock_id=" + red);
            CompanyMarket.changeSupply(c, red, 4, start + 1);
            check(
                    !StockAnalysis.chart(c, id, red, 30, 1).bars().getFirst().complete(),
                    "a mid-day observation cannot restore an old opening");
            CommandFixture.insert(c, start, stock);
            CompanyLedger.refresh(c, start + 72);
            var bars = StockAnalysis.chart(c, id, stock, 30, 1).bars();
            check(
                    bars.size() == 4
                            && !bars.get(1).complete()
                            && bars.get(1).fair() == 0
                            && bars.getLast().complete(),
                    "past quiet catch-up is close only");
            check(
                    bars.getFirst().dividend() == 3 && bars.getFirst().events() >= 2,
                    "public event and payout markers");
            var compared = StockAnalysis.compare(c, 7, List.of(stock, red));
            check(
                    compared.lines().size() == 2
                            && compared.lines().getFirst().firstIndex() == 3
                            && compared.lines().getFirst().change() != null,
                    "shared date range preserves missing early dates");
            var events = CompanyEvents.range(c, 0, day, day + 3);
            check(
                    events.stream().anyMatch(e -> e.headline().contains("红石工业"))
                            && events.stream().anyMatch(e -> e.headline().contains("落成"))
                            && events.stream().anyMatch(e -> e.headline().contains("新高")),
                    "events carry real sources");
            q.executeUpdate("UPDATE community_event SET hidden=TRUE");
            check(
                    CompanyEvents.range(c, 0, day, day + 3).stream()
                            .noneMatch(
                                    e ->
                                            e.headline().contains("落成")
                                                    || e.headline().contains("红石工业")),
                    "moderation applied on read");
            long first = LocalDate.of(2024, 1, 1).toEpochDay();
            q.executeUpdate(
                    "INSERT INTO market_work_day(company_key,quote_day,units) VALUES ('sky',"
                            + first
                            + ",200),('red',"
                            + first
                            + ",200)");
            long end = LocalDate.of(2024, 12, 31).toEpochDay();
            q.executeUpdate("UPDATE company_clock SET epoch_hour=" + ((end + 1) * 24));
            check(
                    CompanyEvents.range(c, 0, end, end).stream()
                                    .filter(e -> e.source().contains("年度"))
                                    .count()
                            == 2,
                    "joint industry winners, fully measured year only");
            check(
                    CompanyEvents.range(c, 0, first - 1, first - 1).stream()
                            .noneMatch(e -> e.source().contains("年度")),
                    "do not extrapolate partial years");
        } finally {
            c.rollback(mark);
        }
    }

    static void ledger(Connection c, UUID owner, long stock, long hour) throws SQLException {
        var before = c.setSavepoint();
        var player = cn.contribution.account.AccountService.uuidBytes(owner);
        try {
            try (var q =
                    c.prepareStatement(
                            "INSERT INTO"
                                + " contribution_transaction(transaction_id,idempotency_id,request_hash,"
                                + "player_uuid,player_name,amount,income_delta,balance_before,balance_after,type,source,reason,operator,server_id,created_at)"
                                + " VALUES(?,?,?,?,'CompanyTrader',2,0,838,840,'STOCK','contribution:stock','天际建筑周分红','stock-market','stock-main',CURRENT_TIMESTAMP(6))")) {
                q.setBytes(1, cn.contribution.account.AccountService.uuidBytes(UUID.randomUUID()));
                q.setBytes(2, cn.contribution.account.AccountService.uuidBytes(UUID.randomUUID()));
                q.setBytes(3, new byte[32]);
                q.setBytes(4, player);
                q.executeUpdate();
            }
            try (var q =
                    c.prepareStatement(
                            "INSERT INTO stock_refund(player_uuid,stock_id,amount,claimed)"
                                    + " VALUES(?,?,3,0)")) {
                q.setBytes(1, player);
                q.setLong(2, stock);
                q.executeUpdate();
            }
            try (var copy =
                            c.prepareStatement(
                                    "INSERT INTO contribution_transaction_archive SELECT * FROM"
                                            + " contribution_transaction WHERE player_uuid=? AND"
                                            + " source='contribution:stock'");
                    var remove =
                            c.prepareStatement(
                                    "DELETE FROM contribution_transaction WHERE player_uuid=? AND"
                                            + " source='contribution:stock'")) {
                copy.setBytes(1, player);
                copy.executeUpdate();
                var overlapping = InvestmentReport.load(c, owner, 1);
                check(
                        overlapping.dividends() == 5
                                && overlapping.pending() == 3
                                && overlapping.profit() == 8
                                && overlapping.mismatches() == 0,
                        "overlap and pending refunds count once");
                remove.setBytes(1, player);
                remove.executeUpdate();
                CompanyLedger.refresh(c, (hour / 24 + 1) * 24);
                var archived = InvestmentReport.load(c, owner, 1);
                check(
                        archived.dividends() == 5
                                && archived.mismatches() == 0
                                && archived.samples() == 1
                                && archived.portfolioReturn() == 0
                                && archived.benchmarkReturn() == 0,
                        "archive-only reconciliation and aligned overnight capital");
            }
        } finally {
            c.rollback(before);
        }
    }

    private static void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
    }

    private static class CommandFixture {
        static void insert(Connection c, long start, long stock) throws SQLException {
            long seconds = start * 3600;
            try (var q = c.createStatement()) {
                q.executeUpdate(
                        "INSERT INTO"
                            + " verified_challenge_week(week_start,theme_key,scale_factor,closed_at,succeeded)"
                            + " VALUES("
                                + seconds
                                + ",'REDSTONE',1,"
                                + seconds
                                + ",TRUE)");
                q.executeUpdate(
                        "INSERT INTO"
                            + " community_event(event_key,category,occurred_at,headline,narrative,author_name)"
                            + " VALUES('week-"
                                + seconds
                                + "','challenge',"
                                + seconds
                                + ",'挑战','达成','系统')");
                q.executeUpdate(
                        "INSERT INTO market_payout(stock_id,week_end,budget,distributed) VALUES("
                                + stock
                                + ","
                                + start
                                + ",3,3)");
                q.executeUpdate(
                        "INSERT INTO market_work_day(company_key,quote_day,units) VALUES('sky',"
                                + (start / 24)
                                + ",80)");
                try (var insert =
                        c.prepareStatement(
                                "INSERT INTO"
                                    + " landmark(creation_token,owner_uuid,last_editor_uuid,revision,name,"
                                    + "facility_type,visit_status,server_id,dimension_id,block_x,block_y,block_z,completed_at,builders,designers,introduction,instructions,created_at,updated_at)"
                                    + " VALUES(?,?,?,1,'展览馆','建筑','开放','main',"
                                    + "'minecraft:overworld',0,60,0,?,'abc','abc','','',?,?)")) {
                    for (int i = 1; i <= 3; i++) insert.setBytes(i, new byte[16]);
                    for (int i = 4; i <= 6; i++) insert.setLong(i, seconds);
                    insert.executeUpdate();
                }
                q.executeUpdate(
                        "INSERT INTO"
                            + " community_event(event_key,category,occurred_at,headline,narrative,landmark_id,author_name)"
                            + " SELECT 'flagship','manual',"
                                + seconds
                                + ",'展览馆','落成',landmark_id,'管理' FROM landmark WHERE name='展览馆'");
            }
        }
    }
}
