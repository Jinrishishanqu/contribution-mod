package cn.contribution.stock;

import cn.contribution.account.AccountService;
import cn.contribution.api.AccountTarget;
import cn.contribution.api.BalanceChangeRequest;
import cn.contribution.api.BalanceChangeType;
import cn.contribution.config.ServerConfig;
import cn.contribution.database.DatabaseService;
import cn.contribution.database.DatabaseState;

import net.minecraft.resources.Identifier;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Isolated embedded or loopback-MySQL stock integration; never touches a player's world. */
public final class StockIntegrationChecks {
    public static void main(String[] args) throws Exception {
        boolean mysql = args.length > 0 && args[0].equals("mysql");
        String temporarySchema =
                "contribution_stock_test_"
                        + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        ServerConfig config = new ServerConfig();
        config.database.mode = mysql ? "mysql" : "embedded";
        config.database.jdbcUrl =
                "jdbc:mysql://127.0.0.1:23306/" + temporarySchema + "?serverTimezone=UTC";
        config.database.username = "root";
        Path path =
                mysql
                        ? Path.of("unused-stock-mysql")
                        : Files.createTempDirectory(Path.of("build"), "embedded-stock-")
                                .resolve("contribution");
        try (DatabaseService db = new DatabaseService(config, path)) {
            check(db.start().join() == DatabaseState.AVAILABLE, "migration");
            db.transaction(
                            c -> {
                                CompanyLedgerChecks.run(c);
                                return null;
                            })
                    .join();
            SectorChecks.verify(db);
            StockCoverageChecks.verify(db);
            StockService stocks = new StockService(db, config);
            AccountService accounts = new AccountService(db, "stock-test");
            UUID player = UUID.randomUUID();
            accounts.registerPlayer(player, "StockTester").join();
            accounts.changeBalance(
                            new BalanceChangeRequest(
                                    UUID.randomUUID(),
                                    AccountTarget.byUuid(player),
                                    100000,
                                    BalanceChangeType.EXTERNAL,
                                    Identifier.parse("contribution:test"),
                                    "测试资金",
                                    ""))
                    .join();
            db.transaction(
                            connection -> {
                                StockSettlement.initialize(connection, 2);
                                seedIndustryDay(connection, 1);
                                seedIndustryDay(connection, 2);
                                try (var update =
                                        connection.prepareStatement(
                                                "UPDATE industry_daily SET prosperity = 100 WHERE"
                                                        + " game_day = 2")) {
                                    update.executeUpdate();
                                }
                                check(
                                        StockSettlement.loadIndustries(connection, 1)
                                                .values()
                                                .stream()
                                                .allMatch(
                                                        value -> value.prosperity().signum() == 0),
                                        "historical stocks do not read latest industry state");
                                try {
                                    StockSettlement.loadIndustries(connection, 0);
                                    throw new AssertionError("missing history accepted");
                                } catch (java.sql.SQLException expected) {
                                }
                                StockSettlement.run(connection, 2);
                                return null;
                            })
                    .join();
            var market = stocks.market(player).join();
            check(market.listings().size() == 20, "initial 20 listings");
            db.transaction(
                            connection -> {
                                verifyLegacySymbols(
                                        connection, player, market.listings().getFirst());
                                return null;
                            })
                    .join();
            check(
                    market.listings().stream().map(StockView.Listing::industry).distinct().count()
                            == 9,
                    "all industries");
            check(
                    market.listings().stream()
                            .allMatch(
                                    stock ->
                                            stock.initialPrice() >= 20
                                                    && stock.initialPrice() <= 40),
                    "random initial prices stay within 20-40");
            check(
                    StockTrading.fee(true, 500) == 0
                            && StockTrading.fee(false, 0) == 0
                            && StockTrading.fee(false, 1) == 1
                            && StockTrading.fee(false, 74) == 1
                            && StockTrading.fee(false, 75) == 2
                            && StockTrading.fee(false, 125) == 3,
                    "sell-only rounded fee");
            check(
                    StockSettlement.retirementThreshold(100, 1000) == 250,
                    "historical high raises retirement threshold");
            check(
                    StockSettlement.retirementThreshold(100, 120) == 50,
                    "initial price sets minimum retirement threshold");
            check(
                    StockPricing.retirementThreshold(101, 151) == 50,
                    "odd prices use the same integer threshold in every UI");
            check(StockPricing.priceCap(400) == 4000, "price cap is ten times listing price");
            List<int[]> steepLine = new ArrayList<>();
            StockLineRaster.trace(0, 0, 3, 40, (x, y) -> steepLine.add(new int[] {x, y}));
            check(
                    steepLine.size() >= 41
                            && steepLine.getFirst()[1] == 0
                            && steepLine.getLast()[1] == 40,
                    "steep price curve reaches every vertical pixel");
            for (int i = 1; i < steepLine.size(); i++) {
                int[] last = steepLine.get(i - 1), next = steepLine.get(i);
                check(
                        Math.abs(next[0] - last[0]) <= 1 && Math.abs(next[1] - last[1]) <= 1,
                        "stock curve has no disconnected raster steps");
            }
            List<int[]> thinLine = new ArrayList<>();
            StockLineRaster.traceConnected(0, 0, 3, 40, (x, y) -> thinLine.add(new int[] {x, y}));
            check(
                    thinLine.getFirst()[0] == 0
                            && thinLine.getFirst()[1] == 0
                            && thinLine.getLast()[0] == 3
                            && thinLine.getLast()[1] == 40,
                    "thin curve keeps both endpoints");
            for (int i = 1; i < thinLine.size(); i++) {
                int[] last = thinLine.get(i - 1), next = thinLine.get(i);
                check(
                        Math.abs(next[0] - last[0]) + Math.abs(next[1] - last[1]) == 1,
                        "thin curve connects through one-pixel orthogonal steps");
            }
            check(
                    StockChart.lastMovement(
                                    List.of(
                                            new StockView.PricePoint(1, 100),
                                            new StockView.PricePoint(2, 105),
                                            new StockView.PricePoint(3, 105)))
                            == 1,
                    "flat day retains last upward color");
            check(
                    StockChart.lastMovement(
                                    List.of(
                                            new StockView.PricePoint(1, 105),
                                            new StockView.PricePoint(2, 100),
                                            new StockView.PricePoint(3, 100)))
                            == -1,
                    "flat day retains last downward color");
            check(
                    StockChart.lastMovement(
                                    List.of(
                                            new StockView.PricePoint(1, 100),
                                            new StockView.PricePoint(2, 100)))
                            == 0,
                    "never-changing price remains neutral");
            check(
                    StockLineRaster.dayX(1, 1, 30, 10, 60) == 10
                            && StockLineRaster.dayX(15, 1, 30, 10, 60) > 10
                            && StockLineRaster.dayX(30, 1, 30, 10, 60) == 69,
                    "market price chart spans a fixed thirty-game-day axis");
            StockChart.ExtremaSampler sampler = new StockChart.ExtremaSampler(1000, 512);
            for (int day = 1; day <= 1000; day++)
                sampler.accept(
                        new StockView.PricePoint(day, day == 517 ? 1 : day == 732 ? 900 : 100));
            var sampled = sampler.finish();
            check(
                    sampled.size() <= 512
                            && sampled.getFirst().day() == 1
                            && sampled.getLast().day() == 1000
                            && sampled.stream()
                                    .anyMatch(point -> point.day() == 517 && point.price() == 1)
                            && sampled.stream()
                                    .anyMatch(point -> point.day() == 732 && point.price() == 900),
                    "all-history chart is bounded and preserves endpoints and extrema");
            UUID batchId = UUID.randomUUID();
            check(
                    stocks.openBatch(player, batchId, "1,2", 3, true).join(),
                    "reserve batch identity");
            check(stocks.openBatch(player, batchId, "1,2", 3, true).join(), "retry same batch");
            check(
                    !stocks.openBatch(player, batchId, "1,3", 3, true).join(),
                    "reject changed batch list");
            String symbol = Long.toString(market.listings().getFirst().id());
            db.transaction(
                            connection -> {
                                try (var update =
                                        connection.prepareStatement(
                                                "UPDATE stock_market_state SET game_day = 2,"
                                                        + " day_time = 5000, observed_day = 2,"
                                                        + " observed_time = 5000, observed_at ="
                                                        + " CURRENT_TIMESTAMP(6), updated_at ="
                                                        + " CURRENT_TIMESTAMP(6) WHERE singleton_id"
                                                        + " = 1")) {
                                    update.executeUpdate();
                                }
                                return null;
                            })
                    .join();
            check(
                    stocks.market(player).join().clockDay() == 2,
                    "market displays observed overworld day");
            db.transaction(
                            connection -> {
                                StockMarketClock.publish(
                                        connection, config.serverId, 3 * 24_000L + 5000);
                                return null;
                            })
                    .join();
            check(
                    stocks.market(player).join().clockDay() == 3,
                    "independent heartbeat updates visible clock while settlement is behind");
            boolean foreignClockRejected = false;
            try {
                db.transaction(
                                connection -> {
                                    StockMarketClock.publish(
                                            connection, "foreign-main-server", 4 * 24_000L);
                                    return null;
                                })
                        .join();
            } catch (java.util.concurrent.CompletionException expected) {
                foreignClockRejected = true;
            }
            check(foreignClockRejected, "another main server cannot overwrite clock ownership");
            check(
                    stocks.market(player).join().clockDay() == 3,
                    "rejected heartbeat keeps authoritative clock");
            check(
                    stocks.trade(player, symbol, 1, true, UUID.randomUUID())
                            .join()
                            .message()
                            .contains("核算尚未完成"),
                    "unsettled market day is distinguished from a missing clock");
            var pending = quote(stocks, player, symbol);
            check(
                    pending.maxBuy() == 0
                            && pending.maxSell() == 0
                            && pending.buyReason().contains("核算"),
                    "pending settlement blocks both sides");
            db.transaction(
                            connection -> {
                                try (var update =
                                        connection.prepareStatement(
                                                "UPDATE stock_market_state SET observed_day = 2"
                                                        + " WHERE singleton_id = 1")) {
                                    update.executeUpdate();
                                }
                                return null;
                            })
                    .join();
            UUID buyId = UUID.randomUUID();
            var buy = stocks.trade(player, symbol, 4, true, buyId).join();
            check(buy.success(), "buy: " + buy.message());
            check(buy.fee() == 0 && buy.balance() == 100000 - 4 * buy.price(), "no buy fee");
            check(!stocks.trade(player, symbol, 3, true, buyId).join().success(), "changed retry");
            check(stocks.trade(player, symbol, 4, true, buyId).join().replay(), "idempotent buy");
            check(
                    !stocks.trade(player, symbol, 4, true, UUID.randomUUID()).join().success(),
                    "one buy per day");
            check(
                    !stocks.trade(player, symbol, 1, false, UUID.randomUUID()).join().success(),
                    "no same-day resale");
            check(
                    !stocks.trade(player, symbol, 10000, false, UUID.randomUUID()).join().success(),
                    "holding bound");
            db.transaction(
                            connection -> {
                                try (var crash =
                                        connection.prepareStatement(
                                                "UPDATE stock_listing SET price = initial_price,"
                                                        + " high_price = initial_price * 4,"
                                                        + " wave_base = 1 WHERE stock_id = ?")) {
                                    crash.setLong(1, Long.parseLong(symbol));
                                    crash.executeUpdate();
                                }
                                // A risk notice requires an actual price change on an active day.
                                try (var active =
                                        connection.prepareStatement(
                                                "INSERT INTO stock_sector_day"
                                                    + " (game_day,industry_id,units,builders)"
                                                    + " SELECT game_day,industry_id,10000,1 FROM"
                                                    + " industry_daily WHERE game_day = 2")) {
                                    active.executeUpdate();
                                }
                                StockSettlement.run(
                                        connection,
                                        3,
                                        new java.util.Random(37) {
                                            @Override
                                            public double nextGaussian() {
                                                return -10;
                                            }
                                        });
                                try (var update =
                                        connection.prepareStatement(
                                                "UPDATE stock_market_state SET game_day = 3,"
                                                        + " day_time = 5000, observed_day = 3,"
                                                        + " observed_time = 5000, observed_at ="
                                                        + " CURRENT_TIMESTAMP(6), updated_at ="
                                                        + " CURRENT_TIMESTAMP(6) WHERE singleton_id"
                                                        + " = 1")) {
                                    update.executeUpdate();
                                }
                                return null;
                            })
                    .join();
            db.transaction(
                            connection -> {
                                try (var query =
                                        connection.prepareStatement(
                                                "SELECT COUNT(*) FROM stock_notice WHERE"
                                                    + " player_uuid = ? AND stock_id = ? AND kind ="
                                                    + " 'RISK'")) {
                                    query.setBytes(1, AccountService.uuidBytes(player));
                                    query.setLong(2, Long.parseLong(symbol));
                                    try (var rows = query.executeQuery()) {
                                        rows.next();
                                        check(rows.getInt(1) == 1, "risk notice queued");
                                    }
                                }
                                return null;
                            })
                    .join();
            check(
                    !stocks.trade(player, symbol, 5000, true, UUID.randomUUID()).join().success(),
                    "oversize purchase is rejected before writing a trade");
            UUID sellId = UUID.randomUUID();
            var sell = stocks.trade(player, symbol, 2, false, sellId).join();
            check(sell.success(), "sell: " + sell.message());
            check(
                    sell.fee() == StockTrading.fee(false, 2L * sell.price())
                            && sell.balance() == buy.balance() + 2L * sell.price() - sell.fee(),
                    "net sale");
            check(
                    stocks.trade(player, symbol, 2, false, sellId).join().replay(),
                    "idempotent sell");
            check(
                    accounts.account(AccountTarget.byUuid(player))
                                    .join()
                                    .orElseThrow()
                                    .totalIncome()
                            == 100000,
                    "sale does not count as historical income");
            var detail = stocks.detail(player, symbol, 7).join();
            check(detail.prices().size() == 2, "daily history");
            check(
                    detail.position().quantity() == 2 && detail.position().costBasis() > 0,
                    "remaining position cost basis");
            var dashboard = stocks.dashboard(player).join();
            check(
                    dashboard.portfolio().positions().containsKey(Long.parseLong(symbol)),
                    "portfolio position");
            verifySnapshots(dashboard, detail);
            check(
                    detail.order().maxSell() == 0 && detail.order().sellReason().contains("已卖出"),
                    "sale today blocks selling the remaining position");
            db.transaction(
                            connection -> {
                                try (var query =
                                        connection.prepareStatement(
                                                "SELECT type, income_delta FROM"
                                                    + " contribution_transaction WHERE player_uuid"
                                                    + " = ? AND source = 'contribution:stock' ORDER"
                                                    + " BY record_no")) {
                                    query.setBytes(1, AccountService.uuidBytes(player));
                                    try (var rows = query.executeQuery()) {
                                        check(
                                                rows.next()
                                                        && "SPEND".equals(rows.getString(1))
                                                        && rows.getInt(2) == 0,
                                                "buy ledger type");
                                        check(
                                                rows.next()
                                                        && "STOCK".equals(rows.getString(1))
                                                        && rows.getInt(2) == 0,
                                                "sell ledger type");
                                    }
                                }
                                return null;
                            })
                    .join();
            check(StockChart.draw(detail.prices()).size() == 11, "visible line chart");
            db.transaction(
                            connection -> {
                                try (var stale =
                                        connection.prepareStatement(
                                                "UPDATE stock_market_state SET observed_at ="
                                                    + " '2020-01-01 00:00:00' WHERE singleton_id ="
                                                    + " 1")) {
                                    stale.executeUpdate();
                                }
                                return null;
                            })
                    .join();
            check(
                    stocks.trade(player, symbol, 1, true, UUID.randomUUID())
                            .join()
                            .message()
                            .contains("时钟"),
                    "stale main server closes market");
            var offline = quote(stocks, player, symbol);
            check(
                    offline.maxSell() == 0 && offline.buyReason().contains("时钟"),
                    "direct stock command observes stale heartbeat");
            check(
                    stocks.trade(player, symbol, 2, false, sellId).join().replay(),
                    "stale clock still permits receipt replay");
            var accountBeforeRetirement =
                    accounts.account(AccountTarget.byUuid(player)).join().orElseThrow();
            db.transaction(
                            connection -> {
                                try (var retire =
                                        connection.prepareStatement(
                                                "UPDATE stock_listing SET status = 'RETIRING',"
                                                    + " retirement_day = 3 WHERE stock_id = ?")) {
                                    retire.setLong(1, Long.parseLong(symbol));
                                    retire.executeUpdate();
                                }
                                StockSettlement.closeRetirements(connection, 3);
                                return null;
                            })
                    .join();
            long expectedRefund = (long) sell.price() * 2;
            long actualRefund =
                    db.transaction(
                                    connection -> {
                                        try (var query =
                                                connection.prepareStatement(
                                                        "SELECT amount FROM stock_refund WHERE"
                                                                + " player_uuid = ? AND stock_id ="
                                                                + " ?")) {
                                            query.setBytes(1, AccountService.uuidBytes(player));
                                            query.setLong(2, Long.parseLong(symbol));
                                            try (var row = query.executeQuery()) {
                                                row.next();
                                                return row.getLong(1);
                                            }
                                        }
                                    })
                            .join();
            check(actualRefund == expectedRefund, "full retirement refund");
            db.transaction(
                            connection -> {
                                try (var query =
                                        connection.prepareStatement(
                                                "SELECT COUNT(*) FROM stock_notice WHERE"
                                                    + " player_uuid = ? AND stock_id = ? AND kind ="
                                                    + " 'REFUND'")) {
                                    query.setBytes(1, AccountService.uuidBytes(player));
                                    query.setLong(2, Long.parseLong(symbol));
                                    try (var rows = query.executeQuery()) {
                                        rows.next();
                                        check(rows.getInt(1) == 1, "refund notice queued");
                                    }
                                }
                                return null;
                            })
                    .join();
            var accountAfterRetirement =
                    accounts.account(AccountTarget.byUuid(player)).join().orElseThrow();
            check(
                    accountAfterRetirement.balance()
                            == accountBeforeRetirement.balance() + expectedRefund,
                    "retirement automatically credited at close");
            long expectedProfit =
                    2L * sell.price()
                            - sell.fee()
                            + expectedRefund
                            - (4L * buy.price() + buy.fee());
            check(
                    stocks.dashboard(player).join().portfolio().realizedProfit() == expectedProfit,
                    "portfolio realized profit includes sale fees and retirement refund");
            int incomeBefore = accountBeforeRetirement.totalIncome();
            String claim = stocks.claim(player, UUID.randomUUID()).join();
            check(claim.contains("暂无待领取"), "refund was already credited: " + claim);
            UUID refundRequest =
                    db.transaction(
                                    c -> {
                                        try (var query =
                                                c.prepareStatement(
                                                        "SELECT idempotency_id FROM"
                                                            + " contribution_transaction WHERE"
                                                            + " player_uuid=? AND type='REFUND' AND"
                                                            + " source='contribution:stock'"
                                                            + " LIMIT 1")) {
                                            query.setBytes(1, AccountService.uuidBytes(player));
                                            try (var rows = query.executeQuery()) {
                                                check(rows.next(), "missing automatic refund");
                                                return AccountService.bytesUuid(rows.getBytes(1));
                                            }
                                        }
                                    })
                            .join();
            check(
                    stocks.claim(player, refundRequest).join().contains("未重复发放"),
                    "live refund request replay");
            db.transaction(
                            c -> {
                                try (var copy =
                                                c.prepareStatement(
                                                        "INSERT INTO"
                                                            + " contribution_transaction_archive"
                                                            + " SELECT * FROM"
                                                            + " contribution_transaction WHERE"
                                                            + " idempotency_id=?");
                                        var remove =
                                                c.prepareStatement(
                                                        "DELETE FROM contribution_transaction WHERE"
                                                                + " idempotency_id=?")) {
                                    copy.setBytes(1, AccountService.uuidBytes(refundRequest));
                                    remove.setBytes(1, AccountService.uuidBytes(refundRequest));
                                    check(
                                            copy.executeUpdate() == 1
                                                    && remove.executeUpdate() == 1,
                                            "move one refund into the archive");
                                }
                                return null;
                            })
                    .join();
            check(
                    stocks.claim(player, refundRequest).join().contains("未重复发放"),
                    "archived refund request replay");
            check(
                    stocks.trade(player, symbol, 1, true, refundRequest)
                            .join()
                            .message()
                            .contains("其他账户操作"),
                    "archived request must not become a new order");
            check(
                    accounts.account(AccountTarget.byUuid(player))
                                    .join()
                                    .orElseThrow()
                                    .totalIncome()
                            == incomeBefore,
                    "refund does not count as income");
            long flatStock = market.listings().getLast().id();
            db.transaction(
                            connection -> {
                                try (var remove =
                                        connection.prepareStatement(
                                                "DELETE FROM stock_daily_price WHERE stock_id ="
                                                        + " ?")) {
                                    remove.setLong(1, flatStock);
                                    remove.executeUpdate();
                                }
                                try (var update =
                                        connection.prepareStatement(
                                                "UPDATE stock_listing SET price = 100, high_price ="
                                                    + " 120, low_price = 90 WHERE stock_id = ?")) {
                                    update.setLong(1, flatStock);
                                    update.executeUpdate();
                                }
                                try (var update =
                                        connection.prepareStatement(
                                                "UPDATE stock_market_state SET game_day = 40,"
                                                        + " day_time = 5000, observed_day = 40,"
                                                        + " observed_time = 5000, observed_at ="
                                                        + " CURRENT_TIMESTAMP(6), updated_at ="
                                                        + " CURRENT_TIMESTAMP(6) WHERE singleton_id"
                                                        + " = 1")) {
                                    update.executeUpdate();
                                }
                                try (var insert =
                                        connection.prepareStatement(
                                                "INSERT INTO stock_daily_price(stock_id, game_day,"
                                                        + " price, status) VALUES (?, ?, ?,"
                                                        + " 'ACTIVE')")) {
                                    for (int day = 1; day <= 40; day++) {
                                        insert.setLong(1, flatStock);
                                        insert.setInt(2, day);
                                        insert.setInt(3, day == 1 ? 90 : 100);
                                        insert.addBatch();
                                    }
                                    insert.executeBatch();
                                }
                                return null;
                            })
                    .join();
            var flatDashboard = stocks.dashboard(player).join();
            check(
                    flatDashboard.curves().get(flatStock).size() == 30
                            && StockChart.lastMovement(flatDashboard.curves().get(flatStock)) == 0
                            && flatDashboard.lastDirections().get(flatStock) == 1,
                    "a thirty-day flat chart retains the older upward direction");
            check(
                    stocks.detail(player, Long.toString(flatStock), 7).join().lastDirection() == 1,
                    "a seven-day detail retains the older upward direction");
            var allDetail = stocks.detail(player, Long.toString(flatStock), -1).join();
            check(
                    allDetail.requestedDays() == -1
                            && allDetail.prices().size() == 40
                            && allDetail.prices().getFirst().day() == 1
                            && allDetail.prices().getLast().day() == 40,
                    "all-history detail includes the full listing lifetime");
            check(
                    StockPricing.swanPrice(100, 100, true) == 140
                            && StockPricing.swanPrice(100, 100, false) == 75
                            && StockPricing.swanPrice(1000, 100, true) == 1000,
                    "swan correction is +40/-25 percent and obeys the listing cap");
            db.transaction(
                            connection -> {
                                var online =
                                        List.of(
                                                new StockSwanService.Player(player, "StockTester"),
                                                new StockSwanService.Player(
                                                        UUID.randomUUID(), "SecondTester"),
                                                new StockSwanService.Player(
                                                        UUID.randomUUID(), "bot_Excluded"));
                                var random = new java.util.Random(23);
                                long start = 41L * 24_000 + 2_000;
                                LegacySwanFixture.advance(
                                        connection, 40L * 24_000 + 2_000, online, random);
                                LegacySwanFixture.advance(
                                        connection,
                                        start,
                                        List.of(online.get(0), online.get(2)),
                                        random);
                                try (var query =
                                                connection.prepareStatement(
                                                        "SELECT COUNT(*) FROM stock_swan_event");
                                        var rows = query.executeQuery()) {
                                    rows.next();
                                    check(
                                            rows.getInt(1) == 0,
                                            "one human plus a bot cannot start an event");
                                }
                                LegacySwanFixture.advance(connection, start, online, random);
                                String chosen;
                                try (var query =
                                                connection.prepareStatement(
                                                        "SELECT c.industry_id FROM"
                                                            + " stock_swan_candidate c WHERE EXISTS"
                                                            + " (SELECT 1 FROM stock_listing s"
                                                            + " WHERE s.industry_id = c.industry_id"
                                                            + " AND s.status <> 'DELISTED') ORDER"
                                                            + " BY c.industry_id LIMIT 1");
                                        var rows = query.executeQuery()) {
                                    rows.next();
                                    chosen = rows.getString(1);
                                }
                                verifyCombinedWinner(connection, player, chosen, start);
                                StockSwanService.finishLegacy(connection, start + 4_099, random);
                                check(
                                        StockSwanService.pendingEffects(connection, 42).isEmpty(),
                                        "swan does not decide before the window closes");
                                StockSwanService.finishLegacy(connection, start + 4_100, random);
                                var good = StockSwanService.pendingEffects(connection, 42);
                                check(
                                        good.size() == 1
                                                && good.getFirst().good()
                                                && ("contribution:"
                                                                + good.getFirst().industry().path())
                                                        .equals(chosen),
                                        "combined player gain wins over a larger single-player"
                                                + " gain");
                                check(
                                        StockSwanService.news(connection, start + 4_100).isEmpty(),
                                        "pending good swan cannot reveal tomorrow's price");
                                java.util.Map<Long, Integer> before = new java.util.HashMap<>();
                                java.util.Map<Long, Integer> initials = new java.util.HashMap<>();
                                try (var query =
                                        connection.prepareStatement(
                                                "SELECT stock_id, price, initial_price FROM"
                                                        + " stock_listing WHERE industry_id = ? AND"
                                                        + " status <> 'DELISTED'")) {
                                    query.setString(1, chosen);
                                    try (var rows = query.executeQuery()) {
                                        while (rows.next()) {
                                            before.put(rows.getLong(1), rows.getInt(2));
                                            initials.put(rows.getLong(1), rows.getInt(3));
                                        }
                                    }
                                }
                                check(!before.isEmpty(), "chosen industry has a listed stock");
                                seedIndustryDay(connection, 41);
                                StockSettlement.run(connection, 42);
                                check(
                                        StockSwanService.news(connection, 42L * 24_000 + 2_000)
                                                        .size()
                                                == 1,
                                        "good swan news starts only after pricing");
                                for (var stock : before.entrySet()) {
                                    try (var query =
                                            connection.prepareStatement(
                                                    "SELECT price FROM stock_listing WHERE stock_id"
                                                            + " = ?")) {
                                        query.setLong(1, stock.getKey());
                                        try (var rows = query.executeQuery()) {
                                            rows.next();
                                            check(
                                                    rows.getInt(1)
                                                            == StockPricing.swanPrice(
                                                                    stock.getValue(),
                                                                    initials.get(stock.getKey()),
                                                                    true),
                                                    "good swan replaces the ordinary settlement"
                                                            + " price");
                                        }
                                    }
                                }
                                check(
                                        StockSwanService.pendingEffects(connection, 42).isEmpty(),
                                        "settlement consumes event once");
                                try (var update =
                                        connection.prepareStatement(
                                                "UPDATE stock_swan_schedule SET next_start_day = 43"
                                                        + " WHERE singleton_id = 1")) {
                                    update.executeUpdate();
                                }
                                long badStart = 43L * 24_000 + 2_000;
                                // Ensure every eligible industry has multiple listings, to detect
                                // accidental industry-wide effects.
                                try (var clone =
                                        connection.prepareStatement(
                                                "INSERT INTO stock_listing (item_id, item_name,"
                                                    + " industry_id, listed_day, initial_price,"
                                                    + " price, high_price, low_price, wave_base,"
                                                    + " ou_noise, status, last_price_day) SELECT"
                                                    + " item_id, item_name, industry_id,"
                                                    + " listed_day, initial_price, price,"
                                                    + " high_price, low_price, 0, 0, status,"
                                                    + " last_price_day FROM stock_listing WHERE"
                                                    + " status <> 'DELISTED'")) {
                                    clone.executeUpdate();
                                }
                                LegacySwanFixture.advance(connection, badStart, online, random);
                                StockSwanService.finishLegacy(connection, badStart + 4_100, random);
                                check(
                                        StockSwanService.news(connection, badStart + 4_100).size()
                                                == 1,
                                        "bad swans also wait for next settlement");
                                var bad = StockSwanService.pendingEffects(connection, 44);
                                try (var query =
                                                connection.prepareStatement(
                                                        "SELECT next_start_day FROM"
                                                                + " stock_swan_schedule WHERE"
                                                                + " singleton_id = 1");
                                        var rows = query.executeQuery()) {
                                    rows.next();
                                    check(
                                            rows.getLong(1) >= 49 && rows.getLong(1) <= 103,
                                            "new swan schedule waits six to sixty days");
                                }
                                check(
                                        bad.size() >= 2
                                                && bad.size() <= 4
                                                && bad.stream()
                                                        .noneMatch(StockSwanService.Effect::good)
                                                && bad.stream()
                                                                .map(
                                                                        StockSwanService.Effect
                                                                                ::industry)
                                                                .distinct()
                                                                .count()
                                                        == 2,
                                        "no contribution affects exactly two industries and two to"
                                                + " four stocks");
                                check(
                                        bad.stream()
                                                        .allMatch(
                                                                effect ->
                                                                        effect.targetStockId()
                                                                                != null)
                                                && bad.stream()
                                                                .map(
                                                                        StockSwanService.Effect
                                                                                ::targetStockId)
                                                                .distinct()
                                                                .count()
                                                        == bad.size(),
                                        "all bad targets are distinct and persisted");
                                check(
                                        bad.equals(StockSwanService.pendingEffects(connection, 44)),
                                        "retry never rerolls bad targets");
                                java.util.Map<Long, Integer> badPrices = new java.util.HashMap<>();
                                java.util.Map<Long, Integer> badInitials =
                                        new java.util.HashMap<>();
                                try (var update =
                                        connection.prepareStatement(
                                                "UPDATE stock_listing SET wave_base = 0, ou_noise ="
                                                        + " 0")) {
                                    update.executeUpdate();
                                }
                                try (var query =
                                                connection.prepareStatement(
                                                        "SELECT stock_id, price, initial_price FROM"
                                                                + " stock_listing WHERE status <>"
                                                                + " 'DELISTED'");
                                        var rows = query.executeQuery()) {
                                    while (rows.next()) {
                                        badPrices.put(rows.getLong(1), rows.getInt(2));
                                        badInitials.put(rows.getLong(1), rows.getInt(3));
                                    }
                                }
                                seedIndustryDay(connection, 43);
                                StockSettlement.run(
                                        connection,
                                        44,
                                        new java.util.Random(77) {
                                            @Override
                                            public double nextGaussian() {
                                                return 0;
                                            }
                                        });
                                var targets =
                                        bad.stream()
                                                .map(StockSwanService.Effect::targetStockId)
                                                .collect(java.util.stream.Collectors.toSet());
                                for (var stock : badPrices.entrySet()) {
                                    try (var query =
                                            connection.prepareStatement(
                                                    "SELECT price FROM stock_listing WHERE stock_id"
                                                            + " = ?")) {
                                        query.setLong(1, stock.getKey());
                                        try (var rows = query.executeQuery()) {
                                            rows.next();
                                            int expected =
                                                    targets.contains(stock.getKey())
                                                            ? StockPricing.swanPrice(
                                                                    stock.getValue(),
                                                                    badInitials.get(stock.getKey()),
                                                                    false)
                                                            : stock.getValue();
                                            check(
                                                    rows.getInt(1) == expected,
                                                    "only selected bad stocks drop twenty-five"
                                                            + " percent");
                                        }
                                    }
                                }
                                check(
                                        StockSwanService.pendingEffects(connection, 44).isEmpty(),
                                        "bad effects consumed once");
                                check(
                                        StockSwanService.news(connection, badStart + 4_100).size()
                                                == 3,
                                        "news includes the good industry and two bad industries");
                                return null;
                            })
                    .join();
            verifyTrading(db, stocks, accounts);
            verifyOrderMath();
            verifyCompanyMarket(db, stocks, accounts);
            System.out.println(
                    (mysql ? "MYSQL" : "EMBEDDED")
                            + "_STOCK_PASS: listing, coverage, buy/sell, fees, no same-day resale,"
                            + " idempotency, chart, stale clock, refund, swans, company transition,"
                            + " hourly trading, dividends");
        } finally {
            if (mysql) {
                // Only the random schema created by this invocation is removed; no shared test or
                // player data.
                try (var admin =
                                java.sql.DriverManager.getConnection(
                                        "jdbc:mysql://127.0.0.1:23306/mysql?serverTimezone=UTC",
                                        "root",
                                        "");
                        var remove = admin.createStatement()) {
                    remove.execute("DROP DATABASE IF EXISTS `" + temporarySchema + "`");
                }
            }
        }
    }

    private static void verifyLegacySymbols(
            java.sql.Connection connection, UUID player, StockView.Listing row)
            throws java.sql.SQLException {
        var before = connection.setSavepoint();
        try (var update =
                connection.prepareStatement(
                        "UPDATE stock_listing SET item_name=? WHERE stock_id=?")) {
            String name = "旧股查询测试";
            update.setString(1, name);
            update.setLong(2, row.id());
            update.executeUpdate();
            for (String symbol :
                    List.of(
                            name,
                            row.itemId(),
                            row.itemId().replaceFirst("^minecraft:", ""),
                            Long.toString(row.id()))) {
                var detail = StockListings.detail(connection, player, symbol, 2);
                var tradable = StockListings.tradable(connection, player, symbol);
                check(
                        detail != null
                                && detail.listing().id() == row.id()
                                && tradable != null
                                && tradable.id() == row.id(),
                        "localized legacy stock name, item and numeric symbol resolve"
                                + " consistently");
            }
            check(
                    StockListings.tradable(connection, player, "不存在的中文名称") == null,
                    "missing localized listing is not a database error");
        } finally {
            connection.rollback(before);
        }
    }

    private static void verifyCompanyMarket(
            DatabaseService db, StockService stocks, AccountService accounts) {
        var player = UUID.randomUUID();
        var peer = UUID.randomUUID();
        accounts.registerPlayer(player, "CompanyTrader").join();
        accounts.registerPlayer(peer, "CompanyPeer").join();
        for (var id : List.of(player, peer))
            accounts.changeBalance(
                            new BalanceChangeRequest(
                                    UUID.randomUUID(),
                                    AccountTarget.byUuid(id),
                                    1000,
                                    BalanceChangeType.EXTERNAL,
                                    Identifier.parse("contribution:test"),
                                    "公司交易测试",
                                    ""))
                    .join();
        long hour =
                db.transaction(
                                c -> {
                                    long current = CompanyMarket.now(c);
                                    check(
                                            Math.abs(
                                                            current
                                                                    - System.currentTimeMillis()
                                                                            / 3_600_000L)
                                                    <= 1,
                                            "market uses UTC");
                                    check(
                                            !CompanyMarket.readyForSwitch(c, 123L)
                                                    && CompanyMarket.readyForSwitch(
                                                            c, Long.MAX_VALUE),
                                            "finish old events before switching");
                                    try (var q =
                                            c.prepareStatement(
                                                    "INSERT INTO stock_position"
                                                        + " (player_uuid,stock_id,quantity,bought_day,bought_quantity)"
                                                        + " SELECT ?,stock_id,3,80,3 FROM"
                                                        + " stock_listing WHERE status='ACTIVE'"
                                                        + " ORDER BY stock_id LIMIT 1")) {
                                        q.setBytes(1, AccountService.uuidBytes(peer));
                                        check(q.executeUpdate() == 1, "open legacy lot");
                                    }
                                    var before = c.setSavepoint();
                                    check(
                                            CompanyMarket.refresh(c, 80, current),
                                            "new market initialized");
                                    c.rollback(before);
                                    check(CompanyMarket.hour(c) < 0, "rollback conversion");
                                    check(
                                            CompanyMarket.refresh(c, 80, current)
                                                    && !CompanyMarket.refresh(c, 80, current),
                                            "conversion idempotent");
                                    try (var q =
                                            c.prepareStatement(
                                                    "SELECT a.balance, x.price, x.quantity,"
                                                        + " x.bought_quantity,r.amount,r.claimed"
                                                        + " FROM stock_conversion x JOIN"
                                                        + " contribution_account a ON"
                                                        + " x.player_uuid=a.player_uuid JOIN"
                                                        + " stock_refund r ON r.stock_id=x.stock_id"
                                                        + " AND r.player_uuid=x.player_uuid WHERE"
                                                        + " x.player_uuid=?")) {
                                        q.setBytes(1, AccountService.uuidBytes(peer));
                                        try (var rows = q.executeQuery()) {
                                            check(
                                                    rows.next()
                                                            && rows.getInt(1)
                                                                    == 1000 + rows.getInt(2) * 3
                                                            && rows.getInt(3) == 3
                                                            && rows.getInt(4) == 3
                                                            && rows.getInt(5) == rows.getInt(6)
                                                            && !rows.next(),
                                                    "full fee-free conversion including locked"
                                                            + " shares");
                                        }
                                    }
                                    return current;
                                })
                        .join();
        clock(db, 80, 3000);
        var board = stocks.dashboard(player).join();
        var listings = board.market().listings();
        check(
                listings.size() == 10
                        && listings.stream().allMatch(s -> s.report() != null)
                        && board.market().day() == hour / 24,
                "ten UTC companies");
        var sky = listings.stream().filter(s -> s.name().equals("天际建筑")).findFirst().orElseThrow();
        var symbol = Long.toString(sky.id());
        var shortHistory = stocks.detail(player, symbol, -1).join();
        check(
                shortHistory.order().equals(board.orders().get(sky.id()))
                        && shortHistory.prices().equals(board.curves().get(sky.id())),
                "short history and dashboard use the same company quote");
        db.transaction(
                        connection -> {
                            verifyQuoteQueries(connection, player, hour, sky);
                            return null;
                        })
                .join();
        var missing = stocks.detail(UUID.randomUUID(), symbol, 7).join().order();
        check(
                missing.maxBuy() == 0
                        && missing.maxSell() == 0
                        && missing.buyReason().contains("账户")
                        && missing.sellReason().contains("账户"),
                "missing account should not look like an empty wallet");
        check(
                board.orders().get(sky.id()).maxBuy() == 6 && sky.gross(true, 5) == 161,
                "quote includes final market cap");
        check(
                !stocks.trade(player, symbol, 7, true, UUID.randomUUID()).join().success(),
                "mark cap checked in transaction");
        check(
                !stocks.tradeAt(player, symbol, 5, true, UUID.randomUUID(), 161, hour - 1)
                        .join()
                        .success(),
                "previous hour expires");
        check(
                stocks.trade(peer, symbol, 1, true, UUID.randomUUID()).join().success(),
                "other buyer");
        check(
                !stocks.tradeAt(player, symbol, 5, true, UUID.randomUUID(), 161, hour)
                        .join()
                        .success(),
                "unchanged top price but different total");
        var order = UUID.randomUUID();
        var buy = stocks.tradeAt(player, symbol, 5, true, order, 162, hour).join();
        check(buy.success() && buy.gross() == 162 && buy.balance() == 838, "marginal cost");
        var again = stocks.tradeAt(player, symbol, 5, true, order, 162, hour).join();
        check(
                again.replay() && again.gross() == 162 && again.balance() == 838,
                "replay preserves original cost");
        var analysis = new MarketInsights(db);
        var openBar = analysis.chart(player, sky.id(), 30, 1).join();
        check(
                openBar.bars().getLast().volume() == 6 && Math.abs(openBar.cost() - 32.4) < 0.0001,
                "replayed fills count once and the average cost includes all price steps");
        db.transaction(
                        c -> {
                            StockAnalysisChecks.ledger(c, player, sky.id(), hour);
                            return null;
                        })
                .join();
        var invested = analysis.investment(player, 1).join();
        check(
                invested.invested() == 162
                        && invested.value() == 165
                        && invested.peak() == 165
                        && invested.floating() == 3
                        && invested.mismatches() == 0
                        && invested.industries().size() == 1,
                "open holdings reconcile against stock and account ledgers");
        check(
                quote(stocks, player, symbol).maxSell() == 0
                        && !stocks.trade(player, symbol, 1, false, UUID.randomUUID())
                                .join()
                                .success(),
                "locked until next hour");
        check(
                quote(stocks, player, symbol).maxBuy() == 0
                        && !stocks.trade(player, symbol, 1, true, UUID.randomUUID())
                                .join()
                                .success(),
                "same side once per hour");
        db.transaction(
                        c -> {
                            try (var q =
                                            c.prepareStatement(
                                                    "UPDATE stock_position SET"
                                                        + " eligible=quantity,bought_day=bought_day-1"
                                                        + " WHERE stock_id=?");
                                    var t =
                                            c.prepareStatement(
                                                    "UPDATE stock_trade SET game_day=game_day-1"
                                                            + " WHERE stock_id=?")) {
                                q.setLong(1, sky.id());
                                q.executeUpdate();
                                t.setLong(1, sky.id());
                                t.executeUpdate();
                            }
                            return null;
                        })
                .join();
        clock(db, 80, 3100);
        var detail = stocks.detail(player, symbol, 7).join();
        check(
                detail.order().maxSell() == 5 && detail.order().remainingBuy() == 138,
                "rolling gross quota persists");
        check(
                Long.valueOf(6).equals(detail.order().eligibleTotal())
                        && detail.order()
                                .equals(stocks.dashboard(player).join().orders().get(sky.id())),
                "dashboard and detail include both holders' eligible shares");
        var sell = stocks.tradeAt(player, symbol, 5, false, UUID.randomUUID(), 162, hour).join();
        check(
                sell.success() && sell.gross() == 162 && sell.fee() == 3 && sell.balance() == 997,
                "reverse walks curve and burns fee");
        var result = analysis.investment(player, 1).join();
        check(
                result.realized() == -3
                        && result.returned() == 159
                        && result.fees() == 3
                        && result.profit() == -3
                        && result.worstLoss() == -3
                        && result.mismatches() == 0
                        && result.replay().getFirst().gain() == -3,
                "sale fees are not deducted twice");
        var roundTrip = analysis.chart(player, sky.id(), 30, 1).join().bars().getLast();
        check(
                roundTrip.open() == 32
                        && roundTrip.high() == 33
                        && roundTrip.low() == 32
                        && roundTrip.close() == 32
                        && roundTrip.fair() == 32,
                "real OHLC after a round trip");
        var refreshed = stocks.dashboard(player).join();
        check(
                refreshed.orders().get(sky.id()).eligibleTotal() == null
                        && Long.valueOf(1).equals(quote(stocks, peer, symbol).eligibleTotal()),
                "selling removes the seller's eligible shares from the next quote");
        var row =
                refreshed.market().listings().stream()
                        .filter(s -> s.id() == sky.id())
                        .findFirst()
                        .orElseThrow();
        check(
                row.report().supply() == 1
                        && row.report().eligible() == 0
                        && row.price() == 32
                        && refreshed.curves().get(sky.id()).getLast().price() == 32
                        && refreshed.portfolio().realizedProfit() == -3,
                "supply, chart, cost and entitlement after exit");
    }

    /** Count JDBC statement preparations in the same transaction as the real reads. */
    private static void verifyQuoteQueries(
            java.sql.Connection connection, UUID player, long hour, StockView.Listing sky)
            throws java.sql.SQLException {
        var sql = new ArrayList<String>();
        var measured = CompanyLedgerChecks.trace(connection, sql::add);
        var book = StockListings.dashboard(measured, player, hour);
        check(
                sql.size() == 1
                        && book.states().size() == 10
                        && book.entries().equals(StockListings.directory(connection, player)),
                "ten companies with per-player action keys in one listing query");
        for (String symbol :
                List.of("brick", "minecraft:brick", sky.name(), Long.toString(sky.id()))) {
            sql.clear();
            var detail = StockQueries.detail(measured, player, symbol, 7);
            check(
                    StockListings.tradable(connection, player, symbol).id() == sky.id(),
                    "company name and item symbols also work in the locked trade lookup");
            check(
                    detail.listing().equals(sky)
                            && detail.prices().size() == 1
                            && detail.lastDirection() == 0
                            && detail.range().equals(book.states().get(sky.id()).range()),
                    "directory and single-symbol price data match");
            check(
                    sql.size() == 5 && sql.stream().noneMatch(q -> q.contains("stock_refund")),
                    "short price history and empty portfolio require five reads, got " + sql);
        }
        System.out.println("STOCK_QUERIES_PASS: 1 combined listing query; 5 short-detail reads");
    }

    private static StockOrder quote(StockService stocks, UUID player, String symbol) {
        var order = stocks.detail(player, symbol, 7).join().order();
        check(
                (order.maxBuy() > 0) == order.buyReason().isEmpty()
                        && (order.maxSell() > 0) == order.sellReason().isEmpty(),
                "each blocked side has a reason");
        return order;
    }

    private static void verifyOrderMath() {
        check(
                CompanyPricing.dividend(12, 1, 1) == 1
                        && CompanyPricing.dividend(1, 1, 3) == 0
                        && CompanyPricing.dividend(2, 0, 0) == 0,
                "per-share cap, fractional allocation and no qualified investors");
        for (int supply = 0; supply <= 80; supply++) {
            long pool = 0;
            for (int i = 0; i < supply; i++) pool += 32 + Math.min(i / 4, 8);
            for (int mine = 0; mine <= supply; mine++) {
                long share = mine == 0 ? 0 : pool * mine / supply;
                long fee = mine == 0 ? 0 : Math.max(1, (share + 25) / 50);
                check(
                        CompanyPricing.redemptionNet(32, supply, mine) == share - fee,
                        "estimate matches full reverse curve, floor before fee");
            }
        }
        long largePool = CompanyPricing.gross(32, Integer.MAX_VALUE, false, Integer.MAX_VALUE);
        check(
                CompanyPricing.redemptionShare(largePool, Integer.MAX_VALUE, Integer.MAX_VALUE)
                        == largePool,
                "redemption allocation avoids multiplication overflow");
        var lot = new StockView.Listing(1, "minecraft:stone", "石头", "矿业", 25, 25, "ACTIVE", 10, 2);
        var limits = new StockOrder.Window(5, 5, 2000, true, Integer.MAX_VALUE - 49, 300, 250);
        var sale = limits.quote(lot, 250, 2, true, false);
        check(
                sale.maxSell() == 2 && sale.boughtToday() == 2 && sale.maxBuy() == 0,
                "net proceeds including rounded fee fit exactly in remaining account space");
        var full = new StockOrder.Window(5, 5, 2000, true, Integer.MAX_VALUE, 300, 250);
        check(full.quote(lot, 250, 0, false, false).sellReason().contains("上限"), "full account");
        var tiny = new StockView.Listing(1, "minecraft:stone", "石头", "矿业", 1, 25, "ACTIVE", 10, 2);
        check(
                full.quote(tiny, 10, 0, false, false).maxSell() == 1,
                "fee-only sale at maximum balance");
        var cash = new StockOrder.Window(5, 5, 2000, true, 74, 300, 250);
        check(
                cash.quote(lot, 100, 4, false, false).maxBuy() == 2
                        && cash.quote(lot, 100, 4, false, false).maxSell() == 6,
                "cash and intraday lock constrain independent sides");
        check(
                new StockOrder.Window(1, 1, 2000, true, 100, 300, 0)
                                .quote(lot, 0, 0, false, false)
                                .maxBuy()
                        == 0,
                "opening day gate");
        check(
                cash.quote(
                                new StockView.Listing(
                                        1, "minecraft:stone", "石头", "矿业", 25, 25, "DELISTED", 1, 2),
                                0,
                                0,
                                false,
                                false)
                        .sellReason()
                        .contains("已退市"),
                "delisted stock");
    }

    private static void verifySnapshots(StockView.Dashboard dashboard, StockView.Detail detail) {
        var gson = new com.google.gson.Gson();
        var encoded = gson.toJsonTree(dashboard).getAsJsonObject();
        check(
                dashboard.orders().size() == dashboard.market().listings().size()
                        && dashboard.orders().get(detail.listing().id()).equals(detail.order())
                        && gson.fromJson(encoded, StockView.Dashboard.class)
                                .orders()
                                .equals(dashboard.orders()),
                "direct and dashboard limits agree for every quote input");
        encoded.remove("orders");
        check(
                gson.fromJson(encoded, StockView.Dashboard.class).orders().isEmpty(),
                "legacy dashboard without order map");
        var history = gson.toJsonTree(detail).getAsJsonObject();
        check(
                gson.fromJson(history, StockView.Detail.class).equals(detail),
                "detail snapshot round-trip");
        history.remove("order");
        check(
                gson.fromJson(history, StockView.Detail.class).order() == null,
                "legacy detail without order");
    }

    private static void verifyCombinedWinner(
            java.sql.Connection connection, UUID player, String winner, long start)
            throws java.sql.SQLException {
        UUID other;
        try (var query =
                        connection.prepareStatement(
                                "SELECT player_uuid, second_player_uuid, player_name,"
                                        + " second_player_name, deadline_clock, rule_version FROM"
                                        + " stock_swan_event");
                var rows = query.executeQuery()) {
            check(rows.next(), "event starts with two humans");
            UUID first = AccountService.bytesUuid(rows.getBytes(1));
            UUID second = AccountService.bytesUuid(rows.getBytes(2));
            other = first.equals(player) ? second : first;
            check(
                    !first.equals(second)
                            && !rows.getString(3).startsWith("bot_")
                            && !rows.getString(4).startsWith("bot_"),
                    "distinct humans selected");
            check(
                    rows.getLong(5) == start + 4000 && rows.getInt(6) == 2,
                    "four-hour window and new version persisted");
        }
        String rival;
        try (var query =
                        connection.prepareStatement(
                                "SELECT industry_id FROM stock_swan_candidate ORDER BY"
                                        + " industry_id");
                var rows = query.executeQuery()) {
            int count = 0;
            rival = null;
            while (rows.next()) {
                count++;
                if (!rows.getString(1).equals(winner)) rival = rows.getString(1);
            }
            check(count == 4 && rival != null, "four distinct candidate industries");
        }
        addConstruction(connection, player, winner, 3);
        addConstruction(connection, other, winner, 3);
        addConstruction(connection, player, rival, 5);
    }

    private static void addConstruction(
            java.sql.Connection connection, UUID player, String industry, long amount)
            throws java.sql.SQLException {
        try (var insert =
                connection.prepareStatement(
                        "INSERT INTO player_industry_stats (player_uuid, industry_id, development,"
                                + " updated_at) VALUES (?, ?, ?, CURRENT_TIMESTAMP(6))")) {
            insert.setBytes(1, AccountService.uuidBytes(player));
            insert.setString(2, industry);
            insert.setLong(3, amount);
            insert.executeUpdate();
        }
    }

    private static void seedIndustryDay(java.sql.Connection connection, long day)
            throws java.sql.SQLException {
        try (var insert =
                connection.prepareStatement(
                        "INSERT IGNORE INTO industry_daily (game_day, industry_id,"
                            + " daily_development, total_development, prosperity, config_version,"
                            + " config_hash, settled_at) VALUES (?, ?, 0, 0, 0, 1, ?,"
                            + " CURRENT_TIMESTAMP(6))")) {
            for (var industry : cn.contribution.industry.BuiltInIndustry.values()) {
                insert.setLong(1, day);
                insert.setString(2, "contribution:" + industry.path());
                insert.setBytes(3, new cn.contribution.industry.RuleSnapshot().hash());
                insert.executeUpdate();
            }
        }
    }

    private static void verifyTrading(
            DatabaseService db, StockService stocks, AccountService accounts) {
        // End-of-test fixtures use deterministic prices in the isolated test schema.
        var symbols =
                db.transaction(
                                connection -> {
                                    try (var prices =
                                            connection.prepareStatement(
                                                    "UPDATE stock_listing SET price = 25 WHERE"
                                                            + " status = 'ACTIVE'")) {
                                        prices.executeUpdate();
                                    }
                                    var groups =
                                            new java.util.LinkedHashMap<String, List<String>>();
                                    try (var query =
                                                    connection.prepareStatement(
                                                            "SELECT industry_id, stock_id FROM"
                                                                + " stock_listing WHERE status ="
                                                                + " 'ACTIVE' ORDER BY industry_id,"
                                                                + " stock_id");
                                            var rows = query.executeQuery()) {
                                        while (rows.next())
                                            groups.computeIfAbsent(
                                                            rows.getString(1),
                                                            ignored -> new ArrayList<>())
                                                    .add(Long.toString(rows.getLong(2)));
                                    }
                                    var pair =
                                            groups.values().stream()
                                                    .filter(v -> v.size() >= 2)
                                                    .findFirst()
                                                    .orElseThrow();
                                    var result = new ArrayList<>(pair.subList(0, 2));
                                    groups.values().stream()
                                            .filter(v -> v != pair)
                                            .map(List::getFirst)
                                            .limit(4)
                                            .forEach(result::add);
                                    return result;
                                })
                        .join();
        check(symbols.size() == 6, "five industries for portfolio checks");
        String a = symbols.get(0),
                sameIndustry = symbols.get(1),
                b = symbols.get(2),
                c = symbols.get(3),
                d = symbols.get(4),
                e = symbols.get(5);

        UUID player = UUID.randomUUID();
        accounts.registerPlayer(player, "TradeLimits").join();
        clock(db, 50, 2000);
        check(quote(stocks, player, a).buyReason().contains("余额不足"), "missing buying power");
        check(
                stocks.trade(player, a, 1, true, UUID.randomUUID())
                        .join()
                        .message()
                        .contains("余额不足"),
                "insufficient funds");
        accounts.changeBalance(
                        new BalanceChangeRequest(
                                UUID.randomUUID(),
                                AccountTarget.byUuid(player),
                                1000,
                                BalanceChangeType.EXTERNAL,
                                Identifier.parse("contribution:test"),
                                "交易限额测试",
                                ""))
                .join();
        UUID order = UUID.randomUUID();
        var firstPrice = quote(stocks, player, a);
        check(
                firstPrice.balance() == 1000
                        && firstPrice.maxBuy() == 8
                        && firstPrice.remainingBuy() == 300
                        && firstPrice.totalValue() == 0
                        && firstPrice.industryValue() == 0
                        && firstPrice.maxSell() == 0,
                "direct stock quote before opening dashboard");
        check(
                stocks.tradeAt(player, a, 8, true, order, 24, 50).join().message().contains("刷新")
                        && stocks.tradeAt(player, a, 8, true, order, 25, 49)
                                .join()
                                .message()
                                .contains("刷新")
                        && remaining(db, player) == 300,
                "price and day mismatches do not commit");
        check(
                stocks.tradeAt(player, a, 8, true, order, 25, 50).join().success(),
                "08:00 and exact industry cap");
        var dashboard = stocks.dashboard(player).join();
        var locked = dashboard.orders().get(Long.parseLong(a));
        check(
                locked.equals(quote(stocks, player, a))
                        && locked.balance() == 800
                        && locked.boughtToday() == 8
                        && locked.maxSell() == 0
                        && locked.buyReason().contains("已买入")
                        && locked.sellReason().contains("次日")
                        && locked.totalValue() == 200
                        && locked.industryValue() == 200,
                "fresh purchases locked until next accounting day");
        check(
                dashboard.orders().get(Long.parseLong(sameIndustry)).buyReason().contains("行业")
                        && dashboard.orders().get(Long.parseLong(b)).maxBuy() == 4,
                "sibling stock shares sector cap, unrelated stock shares rolling budget");
        check(
                stocks.trade(player, sameIndustry, 1, true, UUID.randomUUID())
                        .join()
                        .message()
                        .contains("同行业"),
                "second listing still belongs to the same industry");
        check(
                stocks.trade(player, a, 8, true, order).join().replay()
                        && remaining(db, player) == 100,
                "rejected and replayed orders do not consume quota");
        clock(db, 50, 0);
        check(
                stocks.trade(player, b, 4, true, UUID.randomUUID()).join().success(),
                "after clock rollover still day 50");
        clock(db, 50, 1999);
        var beforeSettlement = quote(stocks, player, a);
        check(
                beforeSettlement.day() == 50
                        && beforeSettlement.boughtToday() == 8
                        && beforeSettlement.maxSell() == 0
                        && quote(stocks, player, c).buyReason().contains("24h"),
                "midnight does not reset T+1 or real-time quota");
        check(
                stocks.trade(player, a, 1, false, UUID.randomUUID())
                        .join()
                        .message()
                        .contains("当日买入"),
                "still T+0 before 08:00");
        check(
                stocks.trade(player, c, 1, true, UUID.randomUUID())
                        .join()
                        .message()
                        .contains("24小时"),
                "exact daily quota reached");
        clock(db, 51, 2000);
        check(
                stocks.tradeAt(player, a, 8, true, order, 25, 50).join().replay()
                        && quote(stocks, player, a).maxSell() == 8,
                "old receipt replays before stale quote check");
        check(
                stocks.trade(player, a, 1, false, UUID.randomUUID()).join().success(),
                "T+1 opens at settlement");
        check(remaining(db, player) == 0, "sales and game days do not reset rolling quota");
        expirePurchase(db, player, a);
        check(remaining(db, player) == 200, "only purchases older than 24 real hours roll off");
        setPrice(db, b, 50);
        check(
                stocks.trade(player, b, 1, true, UUID.randomUUID())
                        .join()
                        .message()
                        .contains("同行业"),
                "mark to market instead of historical cost");
        check(
                stocks.trade(player, c, 8, true, UUID.randomUUID()).join().success(),
                "replenished quota");
        expirePurchase(db, player, c);
        clock(db, 51, 23_999);
        check(
                stocks.trade(player, d, 1, true, UUID.randomUUID()).join().success(),
                "new value 175 + 200 + 200 + 25 reaches cap");
        check(quote(stocks, player, e).buyReason().contains("总持仓"), "portfolio cap shown in quote");
        check(
                stocks.trade(player, e, 1, true, UUID.randomUUID())
                        .join()
                        .message()
                        .contains("总持仓"),
                "portfolio cap across industries");

        clock(db, 52, 2000);
        setPrice(db, a, 100);
        check(quote(stocks, player, a).maxSell() == 7, "over-limit portfolio can liquidate");
        check(
                stocks.trade(player, a, 7, false, UUID.randomUUID()).join().success(),
                "over-limit positions can exit");
        setPrice(db, c, 1);
        int balance = accounts.account(AccountTarget.byUuid(player)).join().orElseThrow().balance();
        UUID tinyOrder = UUID.randomUUID();
        var tiny = stocks.trade(player, c, 1, false, tinyOrder).join();
        check(
                tiny.success()
                        && tiny.fee() == 1
                        && tiny.balance() == balance
                        && stocks.trade(player, c, 1, false, tinyOrder).join().replay(),
                "one-point sale");
        db.transaction(
                        connection -> {
                            try (var mark =
                                    connection.prepareStatement(
                                            "UPDATE stock_listing SET status = 'RETIRING',"
                                                    + " retirement_day = 52 WHERE stock_id IN (?,"
                                                    + " ?)")) {
                                mark.setLong(1, Long.parseLong(b));
                                mark.setLong(2, Long.parseLong(d));
                                check(mark.executeUpdate() == 2, "two retiring positions");
                            }
                            return null;
                        })
                .join();
        clock(db, 52, 7999);
        var retiring = quote(stocks, player, b);
        check(
                retiring.maxBuy() == 0
                        && retiring.maxSell() == 4
                        && retiring.buyReason().contains("退市"),
                "before 14:00 retiring stock is sell-only");
        check(
                stocks.trade(player, b, 1, true, UUID.randomUUID()).join().message().contains("退市"),
                "no retiring purchases");
        check(
                stocks.trade(player, b, 1, false, UUID.randomUUID()).join().success(),
                "retiring sale before 14:00");
        clock(db, 52, 8000);
        check(quote(stocks, player, d).sellReason().contains("14:00"), "retiring cutoff in quote");
        check(
                stocks.trade(player, d, 1, false, UUID.randomUUID())
                        .join()
                        .message()
                        .contains("14:00"),
                "retiring window closes independently of settlement worker");
        clock(db, 52, 0);
        check(
                stocks.trade(player, d, 1, false, UUID.randomUUID())
                        .join()
                        .message()
                        .contains("14:00"),
                "world clock wrap cannot reopen a retiring stock");

        UUID race = UUID.randomUUID();
        accounts.registerPlayer(race, "ConcurrentBuy").join();
        accounts.changeBalance(
                        new BalanceChangeRequest(
                                UUID.randomUUID(),
                                AccountTarget.byUuid(race),
                                1000,
                                BalanceChangeType.EXTERNAL,
                                Identifier.parse("contribution:test"),
                                "并发限额测试",
                                ""))
                .join();
        clock(db, 53, 2000);
        var first = stocks.trade(race, a, 2, true, UUID.randomUUID());
        var second = stocks.trade(race, e, 8, true, UUID.randomUUID());
        check(
                first.join().success() != second.join().success() && remaining(db, race) == 100,
                "concurrent orders cannot exceed the shared rolling limit");
    }

    private static void clock(DatabaseService db, long day, int time) {
        db.transaction(
                        connection -> {
                            try (var update =
                                    connection.prepareStatement(
                                            "UPDATE stock_market_state SET game_day = ?,"
                                                    + " observed_day = ?, observed_time = ?,"
                                                    + " observed_at = CURRENT_TIMESTAMP(6) WHERE"
                                                    + " singleton_id = 1")) {
                                update.setLong(1, day);
                                update.setLong(2, time < 2000 ? day + 1 : day);
                                update.setInt(3, time);
                                update.executeUpdate();
                            }
                            return null;
                        })
                .join();
    }

    private static void setPrice(DatabaseService db, String symbol, int price) {
        db.transaction(
                        connection -> {
                            try (var update =
                                    connection.prepareStatement(
                                            "UPDATE stock_listing SET price = ? WHERE stock_id"
                                                    + " = ?")) {
                                update.setInt(1, price);
                                update.setLong(2, Long.parseLong(symbol));
                                update.executeUpdate();
                            }
                            return null;
                        })
                .join();
    }

    private static void expirePurchase(DatabaseService db, UUID player, String symbol) {
        db.transaction(
                        connection -> {
                            try (var update =
                                    connection.prepareStatement(
                                            "UPDATE stock_trade SET created_at ="
                                                + " CURRENT_TIMESTAMP(6) - INTERVAL '25' HOUR WHERE"
                                                + " player_uuid = ? AND stock_id = ? AND side ="
                                                + " 'BUY'")) {
                                update.setBytes(1, AccountService.uuidBytes(player));
                                update.setLong(2, Long.parseLong(symbol));
                                check(update.executeUpdate() == 1, "test purchase aged");
                            }
                            return null;
                        })
                .join();
    }

    private static long remaining(DatabaseService db, UUID player) {
        return db.transaction(connection -> StockTrading.remaining(connection, player)).join();
    }

    private static void check(boolean condition, String label) {
        if (!condition) throw new AssertionError(label);
    }
}
