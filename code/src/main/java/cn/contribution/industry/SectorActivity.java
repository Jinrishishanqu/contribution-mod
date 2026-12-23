package cn.contribution.industry;

import cn.contribution.account.AccountService;
import cn.contribution.telemetry.Telemetry;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.*;

/** Closed, rate-limited player work. Only visited by database workers, never a world tick. */
public final class SectorActivity {
    private static final int WINDOW = 6;
    private static final int UNITS = 20;
    private static final int ACTIVE = 100 * UNITS;
    private static final int BONUS_LIMIT = 400 * UNITS;
    private static final BuiltInIndustry[] ALL = BuiltInIndustry.values();

    private SectorActivity() {}

    public record Summary(long day, long units, int builders, long total, int samples) {
        public boolean cold() {
            return samples == WINDOW && total < ACTIVE;
        }

        public int points() {
            return Math.toIntExact(units / UNITS);
        }

        public int average() {
            return Math.toIntExact(total / (samples * UNITS));
        }

        public double meanPoints() {
            return total / (double) (samples * UNITS);
        }
    }

    private static BuiltInIndustry resolve(String id) throws SQLException {
        for (var industry : ALL) if (id.equals("contribution:" + industry.path())) return industry;
        throw new SQLException("Unknown activity sector " + id);
    }

    /**
     * Before is exclusive. Reading at most 54 rows also pins catch-up to the right historical day.
     */
    public static Map<BuiltInIndustry, Summary> window(Connection c, long before)
            throws SQLException {
        var result = new EnumMap<BuiltInIndustry, Summary>(BuiltInIndustry.class);
        try (var query =
                c.prepareStatement(
                        "SELECT game_day,industry_id,units,builders FROM stock_sector_day WHERE"
                            + " game_day < ? ORDER BY game_day DESC,industry_id DESC LIMIT ?")) {
            query.setLong(1, before);
            query.setInt(2, WINDOW * ALL.length);
            try (var rows = query.executeQuery()) {
                long lastDay = Long.MIN_VALUE;
                int inDay = 0;
                while (rows.next()) {
                    long day = rows.getLong(1);
                    if (lastDay != day) {
                        if (inDay != 0 && inDay != ALL.length) throw incomplete(lastDay);
                        lastDay = day;
                        inDay = 0;
                    }
                    inDay++;
                    var industry = resolve(rows.getString(2));
                    long units = rows.getLong(3);
                    var prior = result.get(industry);
                    result.put(
                            industry,
                            prior == null
                                    ? new Summary(day, units, rows.getInt(4), units, 1)
                                    : new Summary(
                                            prior.day,
                                            prior.units,
                                            prior.builders,
                                            Math.addExact(prior.total, units),
                                            prior.samples + 1));
                }
                if (inDay != 0 && inDay != ALL.length) throw incomplete(lastDay);
            }
        }
        return result;
    }

    private static SQLException incomplete(long day) {
        return new SQLException("Incomplete active sector snapshot for day " + day);
    }

    /**
     * Part of the leased industry close transaction. A retry sees either all work or none of it.
     */
    public static void close(Connection c, long day) throws SQLException {
        long[] totals = new long[ALL.length];
        int[] builders = new int[ALL.length];
        boolean any = false, active = false;
        try (var q =
                c.prepareStatement(
                        "SELECT industry_id,SUM(units),COUNT(*) FROM stock_work"
                                + " WHERE game_day=? AND units>0 GROUP BY industry_id")) {
            q.setLong(1, day);
            try (var rows = q.executeQuery()) {
                while (rows.next()) {
                    int index = resolve(rows.getString(1)).ordinal();
                    totals[index] = rows.getLong(2);
                    builders[index] = rows.getInt(3);
                    active |= totals[index] >= ACTIVE;
                    any = true;
                }
            }
        }
        if (active) {
            var prior = window(c, day);
            if (prior.values().stream().anyMatch(Summary::cold)) grant(c, day, prior);
            try (var insert =
                    c.prepareStatement(
                            "INSERT INTO stock_sector_day (game_day,industry_id,units,builders)"
                                    + " VALUES (?,?,?,?)")) {
                for (var industry : ALL) {
                    insert.setLong(1, day);
                    insert.setString(2, "contribution:" + industry.path());
                    insert.setLong(3, totals[industry.ordinal()]);
                    insert.setInt(4, builders[industry.ordinal()]);
                    insert.addBatch();
                }
                insert.executeBatch();
            }
        }
        if (any) {
            try (var delete = c.prepareStatement("DELETE FROM stock_work WHERE game_day=?")) {
                delete.setLong(1, day);
                delete.executeUpdate();
            }
        }
    }

    private static void grant(Connection c, long day, Map<BuiltInIndustry, Summary> prior)
            throws SQLException {
        // One credit update per eligible builder; never put bonus points back into work.
        Map<UUID, Long> awards = new TreeMap<>();
        try (var q =
                c.prepareStatement(
                        "SELECT player_uuid,industry_id,units FROM stock_work WHERE game_day=?")) {
            q.setLong(1, day);
            try (var rows = q.executeQuery()) {
                while (rows.next()) {
                    var industry = resolve(rows.getString(2));
                    if (!prior.get(industry).cold()) continue;
                    long work = rows.getLong(3);
                    long bonus = Math.min(BONUS_LIMIT, work) / 4;
                    if (bonus <= 0) continue;
                    UUID player = AccountService.bytesUuid(rows.getBytes(1));
                    awards.merge(player, bonus, Long::sum);
                    if (Telemetry.enabled()) {
                        Telemetry.committed(
                                "activity_support",
                                player,
                                "game_day",
                                day,
                                "industry",
                                "contribution:" + industry.path(),
                                "work_units",
                                work,
                                "bonus_units",
                                bonus);
                    }
                }
            }
        }
        if (awards.isEmpty()) return;
        try (var update =
                c.prepareStatement(
                        "UPDATE player_activity_credit SET earned_units=LEAST(earned_units,?)+?,"
                                + " support_units=LEAST(support_units,?)+? WHERE player_uuid=?")) {
            for (var entry : awards.entrySet()) {
                long bonus = entry.getValue();
                update.setLong(1, Long.MAX_VALUE - bonus);
                update.setLong(2, bonus);
                update.setLong(3, Long.MAX_VALUE - bonus);
                update.setLong(4, bonus);
                update.setBytes(5, AccountService.uuidBytes(entry.getKey()));
                update.addBatch();
            }
            for (int count : update.executeBatch())
                if (count == 0)
                    throw new SQLException("Missing activity ledger during support payment");
        }
    }
}
