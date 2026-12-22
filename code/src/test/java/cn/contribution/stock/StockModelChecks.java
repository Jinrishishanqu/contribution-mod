package cn.contribution.stock;

import cn.contribution.config.ServerConfig;
import cn.contribution.database.DatabaseService;
import cn.contribution.database.DatabaseState;
import cn.contribution.industry.BuiltInIndustry;
import cn.contribution.industry.IndustryProsperity;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;

/** Economic boundaries and transactional persistence in a fresh isolated world database. */
public final class StockModelChecks {
    public static void main(String[] args) throws Exception {
        StockCatalogChecks.verify();
        verifyUpgrade();
        verifyScenarios();
        for (long stable : new long[] {0, 1, 100, 1000000}) {
            var baseline = BigDecimal.valueOf(stable);
            check(
                    IndustryProsperity.calculate(stable, baseline, baseline).signum() == 0,
                    "stable construction is neutral at every scale");
        }
        check(
                IndustryProsperity.calculate(200, new BigDecimal("101"), new BigDecimal("120"))
                                .signum()
                        > 0,
                "construction growth is positive");
        check(
                IndustryProsperity.calculate(0, new BigDecimal("99"), new BigDecimal("80")).signum()
                        < 0,
                "construction decline is negative");
        check(
                StockPricing.ordinaryPrice(40, 40, 1, 50) == 43
                        && StockPricing.ordinaryPrice(40, 40, -1, -50) == 37,
                "8 percent price band");
        check(
                StockPricing.ordinaryPrice(20, 20, 1, 50) == 21
                        && StockPricing.ordinaryPrice(20, 20, -1, -50) == 19,
                "5 percent price band");
        check(StockPricing.ordinaryPrice(19, 20, 1, 50) == 20, "low stocks can still recover");
        check(StockPricing.ordinaryPrice(400, 40, 1, 50) == 400, "listing cap");
        check(
                StockPricing.dailyReturn(30, 30, 0, 0) == 0
                        && StockPricing.dailyReturn(30, 30, .5, 0) == .02
                        && StockPricing.dailyReturn(30, 30, -.5, 0) == -.02,
                "sector moves in both directions");
        check(
                StockPricing.dailyReturn(25, 25, 1, 0) < StockPricing.dailyReturn(35, 35, 1, 0),
                "defensive listing is less sensitive");
        check(
                StockPricing.dailyReturn(65, 35, 0, 0) < 0
                        && StockPricing.dailyReturn(12, 25, 0, 0) > 0,
                "soft reversion");
        check(
                StockPricing.swanPrice(100, 100, false, 1) == 60
                        && StockPricing.swanPrice(100, 100, false, 2) == 75
                        && StockPricing.swanPrice(102, 100, false) == 77,
                "legacy swans preserved and new swans rounded");
        System.out.println(
                "STOCK_MODEL_PASS: sector changes, price bands, low prices, legacy migration");
    }

    /** Reproducible one-day distributions, using the actual integer prices and sale fee. */
    private static void verifyScenarios() {
        for (int first : new int[] {25, 35}) {
            int shares = 5;
            for (int work : new int[] {-1000, 0, 1000}) {
                double signal = StockSignal.change(Math.max(0, work), Math.max(0, -work));
                var rng = new java.util.Random(263);
                int up = 0, down = 0, profit = 0;
                for (int i = 0; i < 10000; i++) {
                    int price =
                            StockPricing.ordinaryPrice(first, first, signal, rng.nextGaussian());
                    if (price > first) up++;
                    if (price < first) down++;
                    long gross = shares * price;
                    if (gross - StockTrading.fee(false, gross) > first * shares) profit++;
                }
                check(up > 0 && down > 0, "no certain outcome even with a large project");
                check(
                        work == 0 ? Math.abs(up - down) < 300 : work > 0 ? up > down : down > up,
                        "project signal direction");
                System.out.printf(
                        "STOCK_SCENARIO initial=%d work=%d up=%d down=%d flat=%d profit=%d%n",
                        first, work, up, down, 10000 - up - down, profit);
            }
        }
    }

    private static void verifyUpgrade() throws Exception {
        Path path =
                Files.createTempDirectory(Path.of("build"), "stock-upgrade-")
                        .resolve("contribution");
        String url =
                "jdbc:h2:file:"
                        + path.toAbsolutePath().toString().replace('\\', '/')
                        + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_ON_EXIT=FALSE";
        org.flywaydb.core.Flyway.configure()
                .dataSource(url, "sa", "")
                .locations("classpath:db/migration/h2")
                .target("21")
                .load()
                .migrate();
        byte[] hash = new byte[32];
        java.util.UUID eventId = java.util.UUID.randomUUID();
        try (var connection = java.sql.DriverManager.getConnection(url, "sa", "")) {
            for (var industry : BuiltInIndustry.values()) {
                String id = "contribution:" + industry.path();
                try (var insert =
                        connection.prepareStatement(
                                "INSERT INTO industry_daily (game_day, industry_id,"
                                    + " daily_development, total_development, long_ema, short_ema,"
                                    + " prosperity, config_version, config_hash, settled_at) VALUES"
                                    + " (5, ?, 0, 123, 0, 0, -1, 1, ?, CURRENT_TIMESTAMP(6))")) {
                    insert.setString(1, id);
                    insert.setBytes(2, hash);
                    insert.executeUpdate();
                }
                try (var insert =
                        connection.prepareStatement(
                                "INSERT INTO industry_state (industry_id, last_settled_game_day,"
                                    + " total_development, long_ema, short_ema, prosperity,"
                                    + " config_version, config_hash, updated_at) VALUES (?, 5, 123,"
                                    + " 0, 0, -1, 1, ?, CURRENT_TIMESTAMP(6))")) {
                    insert.setString(1, id);
                    insert.setBytes(2, hash);
                    insert.executeUpdate();
                }
            }
            try (var insert =
                    connection.prepareStatement(
                            "INSERT INTO stock_swan_event (event_id, player_uuid, player_name,"
                                + " started_clock, deadline_clock) VALUES (?, ?, 'LegacyHuman', ?,"
                                + " ?)")) {
                insert.setBytes(1, cn.contribution.account.AccountService.uuidBytes(eventId));
                insert.setBytes(
                        2,
                        cn.contribution.account.AccountService.uuidBytes(
                                java.util.UUID.randomUUID()));
                insert.setLong(3, 5 * 24000 + 2000);
                insert.setLong(4, 5 * 24000 + 4000);
                insert.executeUpdate();
            }
            for (int i = 0; i < 3; i++) {
                try (var insert =
                        connection.prepareStatement(
                                "INSERT INTO stock_swan_candidate (event_id, industry_id,"
                                        + " baseline_development) VALUES (?, ?, 0)")) {
                    insert.setBytes(1, cn.contribution.account.AccountService.uuidBytes(eventId));
                    insert.setString(2, "contribution:" + BuiltInIndustry.values()[i].path());
                    insert.executeUpdate();
                }
            }
            try (var update =
                    connection.prepareStatement(
                            "UPDATE stock_swan_schedule SET active_event_id = ? WHERE singleton_id"
                                    + " = 1")) {
                update.setBytes(1, cn.contribution.account.AccountService.uuidBytes(eventId));
                update.executeUpdate();
            }
        }
        try (var db = new DatabaseService(new ServerConfig(), path)) {
            check(db.start().join() == DatabaseState.AVAILABLE, "upgrade from v21");
            db.transaction(
                            c -> {
                                check(
                                        StockSettlement.loadIndustries(c, 5).values().stream()
                                                .allMatch(
                                                        value -> value.prosperity().signum() == 0),
                                        "old stock snapshots translated to neutral without"
                                                + " overwriting history");
                                try (var query =
                                                c.prepareStatement(
                                                        "SELECT prosperity, total_development FROM"
                                                                + " industry_state");
                                        var rows = query.executeQuery()) {
                                    while (rows.next())
                                        check(
                                                rows.getBigDecimal(1).signum() == 0
                                                        && rows.getLong(2) == 123,
                                                "only current derived prosperity corrected");
                                }
                                try (var query =
                                                c.prepareStatement(
                                                        "SELECT prosperity FROM industry_daily");
                                        var rows = query.executeQuery()) {
                                    while (rows.next())
                                        check(
                                                rows.getBigDecimal(1)
                                                                .compareTo(BigDecimal.ONE.negate())
                                                        == 0,
                                                "historical prosperity retained");
                                }
                                StockSettlement.initialize(c, 5);
                                StockSwanService.finishLegacy(
                                        c, 5 * 24000 + 4100, new java.util.Random(7));
                                var effects = StockSwanService.pendingEffects(c, 6);
                                check(
                                        effects.size() == 3
                                                && effects.stream()
                                                        .allMatch(
                                                                effect ->
                                                                        effect.ruleVersion() == 1
                                                                                && !effect.good()),
                                        "old active event completes with three bad industries and"
                                                + " its original rule version");
                                return null;
                            })
                    .join();
        }
    }

    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
