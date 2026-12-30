package cn.contribution.industry;

import cn.contribution.account.AccountService;
import cn.contribution.config.ServerConfig;
import cn.contribution.database.DatabaseService;
import cn.contribution.database.DatabaseState;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;

/** Real transactions test the shared quantity converter, not a duplicate model of it. */
public final class MeasuredStatisticsChecks {
    public static void main(String[] args) throws Exception {
        ServerConfig config = new ServerConfig();
        if (args.length > 0 && args[0].equals("mysql")) {
            config.database.mode = "mysql";
            config.database.username = "root";
            config.database.jdbcUrl =
                    "jdbc:mysql://127.0.0.1:23306/contribution_measured_"
                            + UUID.randomUUID().toString().replace("-", "")
                            + "?serverTimezone=UTC";
        } else config.database.mode = "embedded";
        Path work = Files.createTempDirectory(Path.of("build"), "measured-events-");
        var snapshot = new RuleSnapshot();
        snapshot.events.putAll(GameEventRules.loadBuiltIn().entries());
        snapshot.events.put(
                "contribution:test/observe",
                new GameEventRules.Rule(BuiltInIndustry.values()[0], "successful_action", 1, 0));
        MachineEventChecks.run(work.resolve("observation-test"), snapshot);
        UUID actor = UUID.randomUUID();
        String sector = "processing_manufacturing", event = "contribution:craft/" + sector;
        var first = batch(snapshot, actor, event, 10, 63);
        var second = batch(snapshot, actor, event, 11, 2);
        try (var db = new DatabaseService(config, work.resolve("database"))) {
            check(db.start().join() == DatabaseState.AVAILABLE, "database startup");
            var stats = new StatisticsService(db, config, work.resolve("journal"), snapshot);
            try {
                check(
                        first.affectsThrough(10) && !first.affectsThrough(9),
                        "raw quantities participate in drain barrier");
                write(db, stats, first);
                write(db, stats, first);
                check(
                        value(db, "measurement_remainder", "remainder_amount", actor, event) == 63,
                        "63 persists without points and replay is harmless");
                write(db, stats, second);
                write(db, stats, second);
                check(
                        value(db, "measurement_remainder", "remainder_amount", actor, event) == 1,
                        "cross-day 65 outputs make one point and leave one");
                db.transaction(
                                c -> {
                                    try (var q =
                                            c.prepareStatement(
                                                    "SELECT development FROM player_industry_stats"
                                                            + " WHERE player_uuid=? AND"
                                                            + " industry_id=?")) {
                                        q.setBytes(1, AccountService.uuidBytes(actor));
                                        q.setString(2, "contribution:" + sector);
                                        try (var rows = q.executeQuery()) {
                                            check(
                                                    rows.next() && rows.getLong(1) == 1,
                                                    "personal point once");
                                        }
                                    }
                                    try (var q =
                                            c.prepareStatement(
                                                    "SELECT game_day,development FROM"
                                                            + " industry_day_accumulator WHERE"
                                                            + " industry_id=?")) {
                                        q.setString(1, "contribution:" + sector);
                                        try (var rows = q.executeQuery()) {
                                            check(
                                                    rows.next()
                                                            && rows.getLong(1) == 11
                                                            && rows.getLong(2) == 1
                                                            && !rows.next(),
                                                    "only completion day receives server point");
                                        }
                                    }
                                    return null;
                                })
                        .join();
                UUID other = UUID.randomUUID();
                write(db, stats, batch(snapshot, other, event, 11, 63));
                write(
                        db,
                        stats,
                        batch(snapshot, actor, "contribution:craft/energy_chemical", 11, 63));
                check(
                        value(db, "measurement_remainder", "remainder_amount", actor, event) == 1,
                        "no cross-player or cross-industry mixing");
                var rejected = batch(snapshot, actor, event, 12, 63);
                try {
                    db.transaction(
                                    c -> {
                                        stats.writeBatch(c, rejected);
                                        throw new java.sql.SQLException("forced rollback");
                                    })
                            .join();
                    throw new AssertionError("rollback expected");
                } catch (java.util.concurrent.CompletionException expected) {
                }
                check(
                        value(db, "measurement_remainder", "remainder_amount", actor, event) == 1,
                        "transaction rolls remainder back");
                write(db, stats, rejected);
                write(db, stats, rejected);
                check(
                        value(db, "measurement_remainder", "remainder_amount", actor, event) == 0,
                        "retry accounts exactly once");
                write(db, stats, batch(snapshot, actor, "contribution:test/observe", 12, 19));
                check(
                        value(
                                        db,
                                        "event_activity_day",
                                        "SUM(raw_amount)",
                                        actor,
                                        "contribution:test/observe")
                                == 19,
                        "zero-value observations preserve raw activity");
                check(
                        value(
                                        db,
                                        "measurement_remainder",
                                        "remainder_amount",
                                        actor,
                                        "contribution:test/observe")
                                == -1,
                        "observation creates no reward remainder");
                String observed = "contribution:test/observe";
                UUID emitter = UUID.randomUUID();
                write(db, stats, batch(snapshot, emitter, observed, 11, Long.MAX_VALUE - 2));
                var more = batch(snapshot, emitter, observed, 11, 4);
                write(db, stats, more);
                write(db, stats, more);
                check(
                        value(db, "event_activity_day", "raw_amount", emitter, observed)
                                == Long.MAX_VALUE,
                        "same-key duplicate update saturates without overflow");
                if (config.database.mode.equals("mysql"))
                    verifySharedDatabase(config, db, stats, work, snapshot, event);
                var writer =
                        StatisticsService.class.getDeclaredMethod(
                                "writeJournal", StatisticsService.Batch.class);
                writer.setAccessible(true);
                writer.invoke(stats, second);
                var reader = StatisticsService.class.getDeclaredMethod("readJournal", Path.class);
                reader.setAccessible(true);
                var recovered =
                        (StatisticsService.Batch)
                                reader.invoke(
                                        null,
                                        work.resolve("journal").resolve(second.id() + ".bin"));
                check(
                        recovered.id().equals(second.id())
                                && recovered.measured().equals(second.measured())
                                && java.util.Arrays.equals(
                                        recovered.configHash(), second.configHash()),
                        "CSU5 journal round-trip");
                write(db, stats, recovered);
                check(
                        value(db, "event_activity_day", "SUM(raw_amount)", actor, event) == 128,
                        "journal replay does not duplicate raw activity");
            } finally {
                stats.close();
            }
        }
        try (var db = new DatabaseService(config, work.resolve("database"))) {
            check(db.start().join() == DatabaseState.AVAILABLE, "database reopen");
            check(
                    value(db, "measurement_remainder", "remainder_amount", actor, event) == 0,
                    "remainder survives reopen");
        }
        System.out.println(
                "MEASURED_EVENTS_PASS: 64 outputs, separation, cross-day, replay, rollback,"
                        + " journal, reopen, observation");
    }

    private static void verifySharedDatabase(
            ServerConfig config,
            DatabaseService main,
            StatisticsService first,
            Path work,
            RuleSnapshot rules,
            String event)
            throws Exception {
        var follower = new ServerConfig();
        follower.serverId = "secondary";
        follower.mainServer = false;
        follower.statisticsServers = new String[] {"survival", "secondary"};
        follower.database = config.database;
        var actor = UUID.randomUUID();
        try (var other = new DatabaseService(follower)) {
            check(
                    other.start().join() == DatabaseState.AVAILABLE,
                    "shared database follower validated");
            var second = new StatisticsService(other, follower, work.resolve("secondary"), rules);
            try {
                var a = batch(rules, actor, event, 23, 37);
                var b = batch(rules, actor, event, 23, 29);
                var left =
                        main.transaction(
                                c -> {
                                    first.writeBatch(c, a);
                                    return null;
                                });
                var right =
                        other.transaction(
                                c -> {
                                    second.writeBatch(c, b);
                                    return null;
                                });
                java.util.concurrent.CompletableFuture.allOf(left, right)
                        .get(30, java.util.concurrent.TimeUnit.SECONDS);
                write(main, first, a);
                write(other, second, b);
                check(
                        value(main, "measurement_remainder", "remainder_amount", actor, event) == 2,
                        "shared 37 + 29 units leave 2");
                check(
                        value(other, "event_activity_day", "SUM(raw_amount)", actor, event) == 66,
                        "shared journals applied once");
            } finally {
                second.close();
            }
        }
    }

    private static StatisticsService.Batch batch(
            RuleSnapshot rules, UUID actor, String event, long day, long count) {
        return new StatisticsService.Batch(
                UUID.randomUUID(),
                1,
                rules.hash(),
                Map.of(),
                Map.of(),
                Map.of(),
                Map.of(),
                Map.of(new MeasuredStatistics.Key(day, actor, event), count));
    }

    private static void write(
            DatabaseService db, StatisticsService stats, StatisticsService.Batch batch) {
        db.transaction(
                        c -> {
                            stats.writeBatch(c, batch);
                            return null;
                        })
                .join();
    }

    private static long value(
            DatabaseService db, String table, String column, UUID actor, String event) {
        return db.transaction(
                        c -> {
                            try (var q =
                                    c.prepareStatement(
                                            "SELECT "
                                                    + column
                                                    + " FROM "
                                                    + table
                                                    + " WHERE actor_uuid=? AND event_id=?")) {
                                q.setBytes(1, AccountService.uuidBytes(actor));
                                q.setString(2, event);
                                try (var rows = q.executeQuery()) {
                                    return rows.next() ? rows.getLong(1) : -1L;
                                }
                            }
                        })
                .join();
    }

    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
