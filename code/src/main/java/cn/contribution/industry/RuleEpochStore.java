package cn.contribution.industry;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.concurrent.ConcurrentHashMap;

/** Per-server cache of frozen rule versions and the SQL for publishing and observing them. */
final class RuleEpochStore {
    record Version(RuleSnapshot snapshot, byte[] hash) {}

    record Epoch(long day, Version version) {}

    // Snapshot IDs are immutable. Workers look up older versions during journal replay, while
    // the server thread may be preparing the next rules from a data-pack reload.
    private final ConcurrentHashMap<String, Version> versions = new ConcurrentHashMap<>();

    Version remember(RuleSnapshot snapshot) {
        // Compute only after capture/parse, never cache a hash in a partially built RuleSnapshot.
        byte[] hash = snapshot.hash();
        return cache(snapshot, hash);
    }

    private Version read(byte[] expected, String json) throws SQLException {
        // An older release can omit fields now emitted by Gson. Journal IDs belong to
        // the original serialized payload, even after a schema upgrade.
        byte[] actual = RuleSnapshot.hashJson(json);
        if (!Arrays.equals(actual, expected))
            throw new SQLException("Published rule snapshot does not match its config_hash");
        return cache(RuleSnapshot.parse(json), actual);
    }

    private Version cache(RuleSnapshot snapshot, byte[] hash) {
        return versions.computeIfAbsent(
                HexFormat.of().formatHex(hash), id -> new Version(snapshot, hash));
    }

    RuleSnapshot snapshot(byte[] hash) {
        Version found = versions.get(HexFormat.of().formatHex(hash));
        return found == null ? null : found.snapshot();
    }

    void loadHistory(Connection connection) throws SQLException {
        // Even versions no longer used by the current day can be needed by a recovery journal.
        try (var query =
                        connection.prepareStatement(
                                "SELECT config_hash, snapshot_json FROM"
                                        + " contribution_rule_snapshot");
                var rows = query.executeQuery()) {
            while (rows.next()) read(rows.getBytes(1), rows.getString(2));
        }
    }

    void publish(Connection connection, long day, Version proposed) throws SQLException {
        try (var query =
                        connection.prepareStatement(
                                "SELECT MAX(game_day) FROM contribution_rule_epoch");
                var rows = query.executeQuery()) {
            rows.next();
            if (rows.getLong(1) > day)
                throw new SQLException("Main world clock is behind the recorded accounting day");
        }
        try (var insert =
                connection.prepareStatement(
                        "INSERT IGNORE INTO contribution_rule_snapshot (config_hash, snapshot_json)"
                                + " VALUES (?, ?)")) {
            insert.setBytes(1, proposed.hash());
            insert.setString(2, proposed.snapshot().json());
            insert.executeUpdate();
        }
        try (var insert =
                connection.prepareStatement(
                        "INSERT IGNORE INTO contribution_rule_epoch (game_day, config_hash) VALUES"
                                + " (?, ?)")) {
            insert.setLong(1, day);
            insert.setBytes(2, proposed.hash());
            insert.executeUpdate();
        }
    }

    Epoch latest(Connection connection) throws SQLException {
        long day;
        byte[] hash;
        // Retain the join: never advance to an epoch missing its snapshot, even on a cache hit.
        try (var query =
                        connection.prepareStatement(
                                "SELECT e.game_day, e.config_hash FROM contribution_rule_epoch e"
                                        + " JOIN contribution_rule_snapshot s USING (config_hash)"
                                        + " ORDER BY e.game_day DESC LIMIT 1");
                var rows = query.executeQuery()) {
            if (!rows.next()) return null;
            day = rows.getLong(1);
            hash = rows.getBytes(2);
        }
        Version version = versions.get(HexFormat.of().formatHex(hash));
        if (version == null) {
            try (var query =
                    connection.prepareStatement(
                            "SELECT snapshot_json FROM contribution_rule_snapshot WHERE config_hash"
                                    + " = ?")) {
                query.setBytes(1, hash);
                try (var rows = query.executeQuery()) {
                    if (!rows.next()) throw new SQLException("Missing published rule snapshot");
                    version = read(hash, rows.getString(1));
                }
            }
        }
        return new Epoch(day, version);
    }
}
