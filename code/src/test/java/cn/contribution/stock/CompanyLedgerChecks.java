package cn.contribution.stock;

import static cn.contribution.account.AccountService.uuidBytes;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.UUID;

/** Runs inside the stock integration transaction on either H2 or MySQL. */
final class CompanyLedgerChecks {
    private static final long MONDAY = LocalDate.of(2023, 12, 25).toEpochDay() * 24;
    private static final String SKY = " FROM stock_company WHERE company_key='sky'";
    private static final String RED = " FROM stock_company WHERE company_key='red'";
    private static final String ACCOUNTS = " FROM contribution_account WHERE player_name=";

    private CompanyLedgerChecks() {}

    static void run(Connection c) throws SQLException {
        var before = c.setSavepoint();
        try {
            pricing();
            var beforeOpening = StockAnalysis.compare(c, 30, java.util.List.of());
            check(
                    beforeOpening.last() == -1 && beforeOpening.lines().isEmpty(),
                    "an uninitialized company clock must not become January 1970");
            projects(c);
            replay(c);
            CompanyLedger.refresh(c, MONDAY);
            CompanyLedger.refresh(c, MONDAY);
            expect(c, "SELECT COUNT(*) FROM stock_company", 10);
            expect(
                    c,
                    "SELECT COUNT(DISTINCT industry_id) FROM stock_listing s"
                            + " JOIN stock_company f ON s.stock_id=f.stock_id",
                    9);
            expect(c, "SELECT COUNT(*) FROM stock_daily_price WHERE game_day=" + MONDAY / 24, 10);
            long sky = number(c, "SELECT stock_id" + SKY);
            long red = number(c, "SELECT stock_id" + RED);
            StockAnalysisChecks.run(c, MONDAY, sky, red);
            quietUpdates(c, sky);
            for (int i = 0; i < 3; i++) {
                account(c, i, i == 0 ? 100 : Integer.MAX_VALUE - (2 - i));
                position(c, i, sky, 5, MONDAY);
            }
            firstWeek(c);
            long newYear = LocalDate.of(2024, 1, 1).toEpochDay() * 24;
            CompanyLedger.refresh(c, newYear);
            expect(c, "SELECT last_budget" + SKY, 1);
            expect(c, "SELECT last_dividend" + SKY, 0);
            expect(c, "SELECT budget" + SKY, 0);
            expect(c, "SELECT points168" + SKY, 2000);
            expect(c, "SELECT SUM(eligible) FROM stock_position WHERE stock_id=" + sky, 15);
            expect(c, "SELECT balance" + ACCOUNTS + "'firm0'", 100);
            position(c, 0, red, 1, newYear);
            CompanyLedger.refresh(c, newYear + 1);
            expect(c, "SELECT points168" + SKY, 0);
            expect(c, "SELECT points168" + RED, 3000);
            // A full week earns at most 12 points for 15 eligible shares. Late buyers get none.
            fullBudget(c, newYear + 1);
            work(c, newYear + 167, "red", 0, 20_000);
            CompanyLedger.refresh(c, newYear + 167);
            expect(c, "SELECT budget" + SKY, 12);
            expect(c, "SELECT budget" + RED, 0);
            long close = newYear + 168;
            var retry = c.setSavepoint();
            CompanyLedger.refresh(c, close);
            verifyPayment(c);
            c.rollback(retry);
            expect(c, "SELECT epoch_hour FROM company_clock", close - 1);
            expect(c, "SELECT balance" + ACCOUNTS + "'firm0'", 100);
            expect(c, "SELECT COUNT(*) FROM company_work", 1);
            CompanyLedger.refresh(c, close);
            CompanyLedger.refresh(c, close);
            CompanyLedger.refresh(c, close - 1);
            expect(c, "SELECT epoch_hour FROM company_clock", close);
            verifyPayment(c);

            // An offline main server may have unclosed rows recorded by other servers.
            // The first boundary uses eligible shares, later ones use the unchanged holdings.
            fullBudget(c, close);
            work(c, close + 2 * 168 + 3, "red", 0, 20_000);
            long later = close + 10L * 365 * 24;
            CompanyLedger.refresh(c, later);
            CompanyLedger.refresh(c, later);
            expect(c, "SELECT epoch_hour FROM company_clock", later);
            expect(c, "SELECT balance" + ACCOUNTS + "'firm0'", 109);
            expect(c, "SELECT SUM(amount-claimed) FROM stock_refund WHERE stock_id=" + sky, 15);
            expect(c, "SELECT COUNT(*) FROM company_work", 0);
            expect(c, "SELECT COUNT(*) FROM stock_company_hour", 0);
            expect(c, "SELECT last_dividend" + SKY, 0);
            expect(
                    c,
                    "SELECT COUNT(*) FROM stock_company WHERE company_key NOT LIKE 'p-%' AND"
                            + " points24+points168+budget=0",
                    10);
            expect(
                    c,
                    "SELECT COUNT(*) FROM stock_listing s JOIN stock_company f ON"
                            + " s.stock_id=f.stock_id WHERE last_price_day="
                            + later / 24
                            + " AND initial_price=fair",
                    10);
            expect(
                    c,
                    "SELECT COUNT(*) FROM stock_daily_price WHERE stock_id="
                            + sky
                            + " AND game_day>="
                            + (later / 24 - 360),
                    361);
            check(
                    number(c, "SELECT COUNT(*) FROM stock_daily_price WHERE stock_id=" + sky) < 400,
                    "the catch-up created unnecessary daily rows for empty years");
        } finally {
            c.rollback(before);
        }
    }

    static Connection trace(Connection connection, java.util.function.Consumer<String> prepared) {
        return (Connection)
                Proxy.newProxyInstance(
                        CompanyLedgerChecks.class.getClassLoader(),
                        new Class<?>[] {Connection.class},
                        (proxy, method, args) -> {
                            if (method.getName().equals("prepareStatement"))
                                prepared.accept((String) args[0]);
                            try {
                                return method.invoke(connection, args);
                            } catch (InvocationTargetException e) {
                                throw e.getCause();
                            }
                        });
    }

    /** Count only quote-table write preparations, without relying on a timing threshold. */
    private static void quietUpdates(Connection c, long sky) throws SQLException {
        var savepoint = c.setSavepoint();
        try {
            int[] writes = new int[3];
            Connection traced =
                    trace(
                            c,
                            sql -> {
                                if (sql.startsWith("UPDATE stock_company SET")) writes[0]++;
                                if (sql.startsWith("UPDATE stock_listing SET")) writes[1]++;
                                if (sql.startsWith("INSERT INTO stock_daily_price ")
                                        || sql.startsWith("UPDATE stock_daily_price ")) writes[2]++;
                            });
            CompanyLedger.refresh(traced, MONDAY + 1);
            check(writes[0] == 0 && writes[1] == 0 && writes[2] == 0, "idle hour rewrote quotes");
            expect(c, "SELECT epoch_hour FROM company_clock", MONDAY + 1);
            work(c, MONDAY + 1, "sky", 0, 20);
            CompanyLedger.refresh(traced, MONDAY + 2);
            expect(c, "SELECT points24" + SKY, 1);
            check(
                    writes[0] == 1 && writes[1] == 0 && writes[2] == 0,
                    "sub-step work should update only its company");
            CompanyMarket.changeSupply(traced, sky, 1, MONDAY + 2);
            expect(c, "SELECT supply" + SKY, 1);
            check(
                    writes[0] == 2 && writes[1] == 0 && writes[2] == 0,
                    "same-step trade rewrote quote");
            CompanyMarket.changeSupply(traced, sky, 3, MONDAY + 2);
            check(writes[0] == 3 && writes[1] == 1 && writes[2] == 1, "step crossing lost chart");
            expect(c, "SELECT price FROM stock_listing WHERE stock_id=" + sky, 33);
            CompanyLedger.refresh(traced, MONDAY + 24);
            expect(
                    c,
                    "SELECT COUNT(*) FROM stock_daily_price WHERE game_day=" + (MONDAY / 24 + 1),
                    10);
            expect(
                    c,
                    "SELECT price FROM stock_daily_price WHERE stock_id="
                            + sky
                            + " AND game_day="
                            + (MONDAY / 24 + 1),
                    33);
        } finally {
            c.rollback(savepoint);
        }
    }

    /**
     * Same accepted player-hours as the offline demo. Compare real SQL snapshots at 84 UTC
     * midnights.
     */
    private static void replay(Connection c) throws SQLException {
        var before = c.setSavepoint();
        try (var in = CompanyLedgerChecks.class.getResourceAsStream("/projects-replay.json")) {
            check(in != null, "Missing project replay fixture");
            var days =
                    com.google.gson.JsonParser.parseString(
                                    new String(
                                            in.readAllBytes(),
                                            java.nio.charset.StandardCharsets.UTF_8))
                            .getAsJsonArray();
            check(days.size() == 84, "expected 12 weeks");
            long hour = MONDAY;
            CompanyLedger.refresh(c, hour);
            try (var snapshot =
                            c.prepareStatement(
                                    "SELECT"
                                        + " COALESCE(p.project_key,f.company_key),f.points24,f.points168,f.fair,s.status,f.budget"
                                        + " FROM stock_company f JOIN stock_listing s ON"
                                        + " f.stock_id=s.stock_id LEFT JOIN stock_project p ON"
                                        + " f.stock_id=p.stock_id WHERE s.status<>'DELISTED'");
                    var preview =
                            c.prepareStatement(
                                    "SELECT project_key FROM stock_project WHERE"
                                            + " phase='PREVIEW'")) {
                int compared = 0;
                for (var day : days) {
                    var d = day.getAsJsonObject();
                    for (var item : d.getAsJsonArray("input")) {
                        var r = item.getAsJsonArray();
                        work(
                                c,
                                hour + r.get(0).getAsInt(),
                                r.get(2).getAsString(),
                                r.get(1).getAsInt(),
                                r.get(3).getAsInt());
                    }
                    hour += 24;
                    CompanyLedger.refresh(c, hour);
                    try (var rows = preview.executeQuery()) {
                        String key = rows.next() ? rows.getString(1) : "";
                        check(
                                key.equals(d.get("notice").getAsString()) && !rows.next(),
                                "unexpected nomination at " + hour);
                    }
                    var expected = new java.util.HashMap<String, com.google.gson.JsonArray>();
                    for (var entry : d.getAsJsonArray("market")) {
                        var r = entry.getAsJsonArray();
                        expected.put(r.get(0).getAsString(), r);
                    }
                    try (var rows = snapshot.executeQuery()) {
                        while (rows.next()) {
                            String key = rows.getString(1);
                            var q = expected.remove(key);
                            check(
                                    q != null
                                            && q.get(1).getAsInt() == rows.getInt(2)
                                            && q.get(2).getAsInt() == rows.getInt(3)
                                            && q.get(3).getAsInt() == rows.getInt(4)
                                            && q.get(4).getAsString().equals(rows.getString(5))
                                            && q.get(5).getAsInt() == rows.getInt(6),
                                    "snapshot mismatch at "
                                            + hour
                                            + " for "
                                            + key
                                            + " expected "
                                            + q);
                            compared++;
                        }
                    }
                    check(expected.isEmpty(), "missing company at " + hour);
                }
                System.out.println(
                        "PROJECT_REPLAY_PASS 84 days, "
                                + compared
                                + " company and project snapshots");
            }
        } catch (java.io.IOException e) {
            throw new SQLException("Project fixture", e);
        } finally {
            c.rollback(before);
        }
    }

    private static void projects(Connection c) throws SQLException {
        var before = c.setSavepoint();
        try {
            check(ProjectMarket.CATALOG.size() == 42, "project catalog");
            CompanyLedger.refresh(c, MONDAY);
            long notice = MONDAY + 24, opens = notice + 24;
            work(c, MONDAY, "mill", 0, 20000);
            work(c, MONDAY, "camp", 0, 20000);
            CompanyLedger.refresh(c, MONDAY + 1);
            expect(c, "SELECT fair FROM stock_company WHERE company_key='mill'", 34);
            expect(c, "SELECT fair FROM stock_company WHERE company_key='camp'", 31);
            work(c, MONDAY + 1, "mill", 0, 1000);
            CompanyLedger.refresh(c, MONDAY + 2);
            expect(c, "SELECT fair FROM stock_company WHERE company_key='mill'", 35);
            expect(c, "SELECT points24 FROM stock_company WHERE company_key='mill'", 1050);
            for (int i = 0; i < 4; i++) {
                work(c, MONDAY + 18 + i, "sky", 0, 20000);
                work(c, MONDAY + 18 + i, "red", 0, 20000);
            }
            CompanyLedger.refresh(c, notice);
            expect(
                    c,
                    "SELECT COUNT(*) FROM stock_project WHERE phase='PREVIEW' AND"
                            + " project_key='logic'",
                    1);
            check(
                    CompanyLedger.news(c, 123).stream().anyMatch(n -> n.text().contains("上市预告")),
                    "preview in both feeds");
            CompanyLedger.refresh(c, opens - 1);
            expect(c, "SELECT COUNT(*) FROM stock_company", 10);
            CompanyLedger.refresh(c, opens);
            long id = number(c, "SELECT stock_id FROM stock_project WHERE phase='ACTIVE'");
            expect(c, "SELECT fair FROM stock_company WHERE stock_id=" + id, 33);
            expect(c, "SELECT points168 FROM stock_company WHERE stock_id=" + id, 4000);
            expect(c, "SELECT price FROM stock_listing WHERE stock_id=" + id, 33);
            account(c, 0, 100);
            position(c, 0, id, 4, opens);
            CompanyLedger.refresh(c, opens + 11 * 24 - 1);
            expect(c, "SELECT COUNT(*) FROM stock_project WHERE phase='ACTIVE'", 1);
            CompanyLedger.refresh(c, opens + 11 * 24);
            long end = opens + 14 * 24;
            expect(c, "SELECT close_hour FROM stock_project WHERE phase='RETIRING'", end);
            expect(c, "SELECT eligible FROM stock_position WHERE stock_id=" + id, 0);
            var report = new StockView.Company(32, 4, 0, 0, 0, 0, "@R:" + end + ":工程", end - 72);
            var listing =
                    new StockView.Listing(
                            id,
                            "minecraft:redstone_lamp",
                            "智能建筑",
                            "土建园林",
                            33,
                            32,
                            "RETIRING",
                            4,
                            opens / 24,
                            report);
            for (int tick : new int[] {0, 2000, 8000, 23000}) {
                var quote =
                        new StockOrder.Window(2, 2, tick, true, 100, 300, 132)
                                .quote(listing, 132, 0, false, false);
                check(
                        quote.maxSell() == 4 && quote.maxBuy() == 0 && report.hoursLeft() == 72,
                        "real time exit only");
            }
            var checkpoint = c.setSavepoint();
            CompanyLedger.refresh(c, end);
            expect(c, "SELECT balance" + ACCOUNTS + "'firm0'", 225);
            c.rollback(checkpoint);
            expect(c, "SELECT balance" + ACCOUNTS + "'firm0'", 100);
            CompanyLedger.refresh(c, end);
            CompanyLedger.refresh(c, end);
            expect(
                    c,
                    "SELECT COUNT(*) FROM stock_listing WHERE status='DELISTED' AND stock_id=" + id,
                    1);
            expect(c, "SELECT COUNT(*) FROM stock_trade WHERE side='EXIT' AND stock_id=" + id, 1);
            expect(c, "SELECT balance" + ACCOUNTS + "'firm0'", 225);
            expect(c, "SELECT COUNT(*) FROM stock_position WHERE stock_id=" + id, 0);
            check(
                    CompanyLedger.news(c, 123).stream().anyMatch(n -> n.text().contains("已清算")),
                    "archive announced");
            long next = end + 28 * 24;
            for (String key : new String[] {"red", "sky"}) work(c, next - 25, key, 0, 20000);
            CompanyLedger.refresh(c, next - 24);
            expect(c, "SELECT COUNT(*) FROM stock_project", 1);
            CompanyLedger.refresh(c, next);
            expect(c, "SELECT COUNT(*) FROM stock_project", 2);
            CompanyLedger.refresh(c, next + 24);
            check(
                    number(c, "SELECT stock_id FROM stock_project WHERE phase='ACTIVE'") != id,
                    "fresh issue identity");
            for (int day = 1; day <= 42; day++)
                for (String key : new String[] {"red", "sky", "farm"})
                    work(c, next + 24 * day, key, 0, 20000);
            CompanyLedger.refresh(c, next + 8 * 24);
            expect(c, "SELECT COUNT(*) FROM stock_project WHERE phase='PREVIEW'", 1);
            CompanyLedger.refresh(c, next + 9 * 24);
            expect(c, "SELECT COUNT(*) FROM stock_project WHERE phase='ACTIVE'", 2);
            CompanyLedger.refresh(c, next + 40 * 24);
            expect(c, "SELECT COUNT(*) FROM stock_project WHERE phase='RETIRING'", 1);
            CompanyLedger.refresh(c, next + 43 * 24);
            expect(c, "SELECT COUNT(*) FROM stock_project WHERE phase='CLOSED'", 2);
            CompanyLedger.refresh(c, next + 87600);
            expect(c, "SELECT COUNT(*) FROM stock_project WHERE phase<>'CLOSED'", 0);
            expect(c, "SELECT COUNT(*) FROM stock_listing WHERE status='ACTIVE'", 10);
        } finally {
            c.rollback(before);
        }
    }

    private static void pricing() {
        check(CompanyPricing.value(30, 0, 0) == 30, "no activity");
        check(CompanyPricing.value(30, 48_000, 336_000) == 44, "saturated activity");
        for (int supply = 0; supply <= 48; supply++) {
            long expected = 0;
            for (int qty = 1; qty <= 48; qty++) {
                expected += 32 + Math.min(8, (supply + qty - 1) / 4);
                check(CompanyPricing.gross(32, supply, true, qty) == expected, "buy curve");
                check(CompanyPricing.gross(32, supply + qty, false, qty) == expected, "sell curve");
            }
        }
        check(
                CompanyPricing.gross(32, 1_000_000_000, true, 10_000) == 400_000L,
                "flat premium above the last step");
    }

    private static void firstWeek(Connection c) throws SQLException {
        // Three players contribute 3000, but the company can only receive 2000 per hour.
        for (int i = 0; i < 3; i++) work(c, MONDAY, "sky", i, 20_000);
        work(c, MONDAY, "red", 0, 19_999);
        work(c, MONDAY + 1, "red", 0, 1);
        work(c, MONDAY + 2, "red", 0, 19_999);
        work(c, MONDAY + 2, "red", 1, 20_000);
        work(c, MONDAY + 3, "red", 0, 20_000);
        work(c, MONDAY + 4, "red", 0, 1);
        CompanyLedger.refresh(c, MONDAY);
        expect(c, "SELECT points24" + SKY, 0);
        CompanyLedger.refresh(c, MONDAY + 1);
        expect(c, "SELECT points24" + SKY, 2000);
        expect(c, "SELECT fair" + SKY, 33);
        expect(c, "SELECT points24" + RED, 999);
        expect(c, "SELECT budget" + RED, 0);
        CompanyLedger.refresh(c, MONDAY + 2);
        expect(c, "SELECT points24" + RED, 1000);
        expect(c, "SELECT budget" + RED, 1);
        CompanyLedger.refresh(c, MONDAY + 4);
        expect(c, "SELECT points24" + RED, 3999);
        expect(c, "SELECT budget" + RED, 1);
        CompanyLedger.refresh(c, MONDAY + 5);
        expect(c, "SELECT points24" + RED, 4000);
        expect(c, "SELECT budget" + RED, 2);
        expect(c, "SELECT COUNT(*) FROM company_work", 0);
        CompanyLedger.refresh(c, MONDAY + 24);
        expect(c, "SELECT points24" + SKY, 2000);
        CompanyLedger.refresh(c, MONDAY + 25);
        expect(c, "SELECT points24" + SKY, 0);
        expect(c, "SELECT points168" + SKY, 2000);
        expect(c, "SELECT fair" + SKY, 32);
        var news = CompanyLedger.news(c, 98765L);
        check(
                !news.isEmpty() && news.stream().allMatch(n -> n.untilClock() == 98765L),
                "live news");
    }

    private static void verifyPayment(Connection c) throws SQLException {
        expect(c, "SELECT last_budget" + SKY, 12);
        expect(c, "SELECT last_dividend" + SKY, 12);
        expect(c, "SELECT last_budget" + RED, 1);
        expect(c, "SELECT last_dividend" + RED, 0);
        expect(c, "SELECT balance" + ACCOUNTS + "'firm0'", 104);
        expect(c, "SELECT balance" + ACCOUNTS + "'firm1'", Integer.MAX_VALUE);
        expect(c, "SELECT balance" + ACCOUNTS + "'firm2'", Integer.MAX_VALUE);
        expect(
                c,
                "SELECT SUM(total_income) FROM contribution_account WHERE player_name LIKE 'firm%'",
                21);
        expect(
                c,
                "SELECT SUM(amount) FROM contribution_transaction WHERE reason='天际建筑周分红'"
                        + " AND income_delta=0 AND type='STOCK'",
                5);
        expect(
                c,
                "SELECT SUM(amount-claimed) FROM stock_refund WHERE stock_id=(SELECT stock_id"
                        + SKY
                        + ")",
                7);
        expect(c, "SELECT COUNT(*) FROM stock_notice WHERE kind='DIVIDEND'", 2);
        check(
                CompanyLedger.news(c, 123).stream().anyMatch(n -> n.text().contains("已分配 12")),
                "last week's reported distribution");
    }

    private static void fullBudget(Connection c, long start) throws SQLException {
        for (int i = 0; i < 13; i++) {
            work(c, start + i, "sky", 0, 20_000);
            work(c, start + i, "sky", 1, 20_000);
        }
    }

    private static byte[] player(int i) {
        return uuidBytes(new UUID(0x7300400050006000L, i + 1L));
    }

    private static void account(Connection c, int i, int cash) throws SQLException {
        try (var q =
                c.prepareStatement(
                        "INSERT INTO contribution_account (player_uuid,player_name,"
                            + "player_name_normalized,balance,total_income,created_at,updated_at)"
                            + " VALUES (?,?,?,?,7,CURRENT_TIMESTAMP(6),CURRENT_TIMESTAMP(6))")) {
            q.setBytes(1, player(i));
            q.setString(2, "firm" + i);
            q.setString(3, "firm" + i);
            q.setInt(4, cash);
            q.executeUpdate();
        }
    }

    private static void position(Connection c, int i, long id, int quantity, long hour)
            throws SQLException {
        try (var q =
                c.prepareStatement(
                        "INSERT INTO stock_position (player_uuid,stock_id,quantity,"
                                + "bought_day,bought_quantity) VALUES (?,?,?,?,?)")) {
            q.setBytes(1, player(i));
            q.setLong(2, id);
            q.setInt(3, quantity);
            q.setLong(4, hour);
            q.setInt(5, quantity);
            q.executeUpdate();
        }
        CompanyMarket.changeSupply(c, id, quantity, hour);
    }

    private static void work(Connection c, long hour, String key, int i, int units)
            throws SQLException {
        try (var q =
                c.prepareStatement(
                        "INSERT INTO company_work (epoch_hour,company_key,player_uuid,"
                                + "units) VALUES (?,?,?,?)")) {
            q.setLong(1, hour);
            q.setString(2, key);
            q.setBytes(3, player(i));
            q.setInt(4, units);
            q.executeUpdate();
        }
    }

    private static long number(Connection c, String sql) throws SQLException {
        try (var q = c.prepareStatement(sql);
                var rows = q.executeQuery()) {
            check(rows.next(), sql);
            return rows.getLong(1);
        }
    }

    private static void expect(Connection c, String sql, long expected) throws SQLException {
        long actual = number(c, sql);
        check(actual == expected, sql + " expected " + expected + ", got " + actual);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
