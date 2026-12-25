package cn.contribution.industry;

import cn.contribution.database.DatabaseService;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Arrays;

/** Exercise the same SQL against embedded H2 and the optional MySQL integration database. */
final class RuleEpochChecks {
    private RuleEpochChecks() {}

    static void run(
            DatabaseService database, long day, RuleSnapshot original, StatisticsService statistics)
            throws Exception {
        verifyBatchRules(statistics, original);
        database.transaction(
                        connection -> {
                            var point = connection.setSavepoint();
                            try {
                                exercise(connection, day, original);
                            } finally {
                                connection.rollback(point);
                            }
                            return null;
                        })
                .join();
    }

    private static void verifyBatchRules(StatisticsService service, RuleSnapshot active)
            throws Exception {
        var current = service.batchRules(active.hash());
        check(service.batchRules(active.hash()) == current, "active batches reuse immutable rules");
        var old = RuleSnapshot.parse(active.json());
        String id = "contribution:logistics/distance/elytra";
        var prior =
                new GameEventRules.Rule(active.events.get(id).industry(), "distance_block", 3, 7);
        old.events.put(id, prior);
        try {
            service.batchRules(old.hash());
            throw new AssertionError("missing historical rules silently accepted");
        } catch (SQLException missing) {
            check(missing.getMessage().contains("retained"), "keep batch for recovery");
        }
        // A full game server is absent; seed just its history as the database loader would.
        var store = RuleManager.class.getDeclaredField("store");
        store.setAccessible(true);
        ((RuleEpochStore) store.get(null)).remember(old);
        check(service.batchRules(old.hash()).rule(id).equals(prior), "replay uses historical rule");
        check(service.batchRules(active.hash()) == current, "replay leaves active rules unchanged");
    }

    private static void exercise(Connection connection, long day, RuleSnapshot original)
            throws SQLException {
        var main = new RuleEpochStore();
        var replica = new RuleEpochStore();
        var first = main.remember(original);
        main.publish(connection, day, first);
        var observed = replica.latest(connection);
        check(
                observed.day() == day && Arrays.equals(first.hash(), observed.version().hash()),
                "new replica loads the live version");
        var warm = countQueries(connection);
        for (int n = 0; n < 64; n++) {
            var same = replica.latest(warm.connection());
            check(
                    same.day() == day && same.version() == observed.version(),
                    "stable day reuses the same snapshot");
        }
        check(
                warm.queries()[0] == 64 && warm.queries()[1] == 0,
                "64 warm polls must only select headers, never JSON");

        main.publish(connection, day + 1, first);
        var advanced = replica.latest(connection);
        check(
                advanced.day() == day + 1 && advanced.version() == observed.version(),
                "new day reuses the same rule version");
        var replacement = RuleSnapshot.parse(original.json());
        replacement.production.put(
                "minecraft:clay_ball", "contribution:process/furnace/material_output");
        var second = main.remember(replacement);
        main.publish(connection, day + 2, second);
        var changed = replica.latest(warm.connection());
        check(
                changed.day() == day + 2
                        && Arrays.equals(changed.version().hash(), second.hash())
                        && changed.version() != first
                        && warm.queries()[1] == 1,
                "one payload read on first change");
        main.publish(connection, day + 2, first);
        check(
                replica.latest(warm.connection()).version() == changed.version()
                        && warm.queries()[1] == 1,
                "existing publication wins, no payload reread");
        String legacyJson = "{\"actions\":{},\"production\":{}}";
        byte[] legacyHash = RuleSnapshot.hashJson(legacyJson);
        try (var insert =
                connection.prepareStatement(
                        "INSERT INTO contribution_rule_snapshot (config_hash,snapshot_json) VALUES"
                                + " (?, ?)")) {
            insert.setBytes(1, legacyHash);
            insert.setString(2, legacyJson);
            insert.executeUpdate();
        }
        var afterRestart = new RuleEpochStore();
        afterRestart.loadHistory(connection);
        check(
                afterRestart.snapshot(legacyHash).events.isEmpty(),
                "older payload remains addressable by its original journal ID");
        check(
                afterRestart.snapshot(first.hash()) != null
                        && afterRestart.snapshot(second.hash())
                                == afterRestart.latest(connection).version().snapshot(),
                "both historical replay and active rules survive restart");
        try {
            main.publish(connection, day, first);
            throw new AssertionError("clock rollback accepted");
        } catch (SQLException expected) {
            check(
                    expected.getMessage().contains("clock is behind"),
                    "unexpected publication error");
        }

        byte[] missing = second.hash().clone();
        missing[0] ^= 1;
        try (var insert =
                connection.prepareStatement(
                        "INSERT INTO contribution_rule_epoch (game_day, config_hash) VALUES (?,"
                                + " ?)")) {
            insert.setLong(1, day + 3);
            insert.setBytes(2, missing);
            insert.executeUpdate();
        }
        check(
                replica.latest(connection).day() == day + 2,
                "a missing body cannot advance the epoch");
        try (var insert =
                connection.prepareStatement(
                        "INSERT INTO contribution_rule_snapshot (config_hash,snapshot_json) VALUES"
                                + " (?, ?)")) {
            insert.setBytes(1, missing);
            insert.setString(2, original.json());
            insert.executeUpdate();
        }
        try {
            replica.latest(connection);
            throw new AssertionError("corrupt published body accepted");
        } catch (SQLException expected) {
            check(
                    expected.getMessage().contains("config_hash")
                            && replica.snapshot(missing) == null,
                    "inconsistent body cannot poison cache");
        }
        System.out.println(
                "RULE_EPOCH_PASS: 64 warm polls, 64 headers, 0 bodies, 1 body on change, restart"
                        + " and rollback");
    }

    private record Reads(Connection connection, int[] queries) {}

    private static Reads countQueries(Connection connection) {
        int[] counts = new int[2];
        var observed =
                (Connection)
                        Proxy.newProxyInstance(
                                RuleEpochChecks.class.getClassLoader(),
                                new Class<?>[] {Connection.class},
                                (proxy, method, args) -> {
                                    if (method.getName().equals("prepareStatement")) {
                                        counts[0]++;
                                        if (args[0].toString().contains("snapshot_json"))
                                            counts[1]++;
                                    }
                                    try {
                                        return method.invoke(connection, args);
                                    } catch (InvocationTargetException failure) {
                                        throw failure.getCause();
                                    }
                                });
        return new Reads(observed, counts);
    }

    private static void check(boolean valid, String message) {
        if (!valid) throw new AssertionError(message);
    }
}
