package cn.contribution.industry;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.Arrays;

/** One reusable set of ten counters for the current sorted (player, UTC hour) group. */
public final class CompanyWork implements AutoCloseable {
    private static final int LIMIT = 20_000;
    private static final BuiltInIndustry[] INDUSTRIES = BuiltInIndustry.values();
    private static final int RARE = INDUSTRIES.length;

    private final long firstHour;
    private final PreparedStatement insert;
    private final long[] units = new long[RARE + 1];
    private long hour = -1;
    private byte[] player;
    private int queued;

    /** Serialize work with the market close. No clock row means the market has not switched. */
    public static long lockHour(Connection connection) throws SQLException {
        try (var query =
                        connection.prepareStatement(
                                "SELECT epoch_hour FROM company_clock WHERE singleton_id=1 FOR"
                                        + " UPDATE");
                var rows = query.executeQuery()) {
            return rows.next() ? rows.getLong(1) : -1;
        }
    }

    CompanyWork(Connection connection) throws SQLException {
        firstHour = lockHour(connection);
        insert =
                firstHour < 0
                        ? null
                        : connection.prepareStatement(
                                "INSERT INTO company_work"
                                    + " (epoch_hour,company_key,player_uuid,units) VALUES (?,?,?,?)"
                                    + " ON DUPLICATE KEY UPDATE units=LEAST("
                                        + LIMIT
                                        + ",units+VALUES(units))");
    }

    /** Keep later hours when the main server is catching up, but never reopen a closed hour. */
    CompanyWork select(byte[] owner, long capturedHour) throws SQLException {
        if (insert == null || capturedHour < firstHour) return null;
        if (hour != capturedHour || !Arrays.equals(player, owner)) {
            queue();
            hour = capturedHour;
            player = owner;
        }
        return this;
    }

    void record(BuiltInIndustry industry, long regular, long prospect) {
        int index = industry.ordinal();
        units[index] += Math.min(regular, LIMIT - units[index]);
        units[RARE] += Math.min(prospect, LIMIT - units[RARE]);
    }

    private static String key(int index) {
        if (index == RARE) return "rare";
        return switch (INDUSTRIES[index]) {
            case CONSTRUCTION_LANDSCAPING -> "sky";
            case MINING_METALLURGY -> "deep";
            case ENERGY_CHEMICAL -> "fire";
            case PROCESSING_MANUFACTURING -> "mill";
            case TECHNOLOGY_MAGIC -> "red";
            case AGRICULTURE_FORESTRY_LIVESTOCK_FISHERY -> "farm";
            case MILITARY_FOOD_MEDICINE -> "camp";
            case CIRCULATION_SERVICES -> "rail";
            case CULTURE_EDUCATION_LIVELIHOOD -> "book";
        };
    }

    private void queue() throws SQLException {
        if (player == null) return;
        for (int i = 0; i < units.length; i++) {
            if (units[i] == 0) continue;
            insert.setLong(1, hour);
            insert.setString(2, key(i));
            insert.setBytes(3, player);
            insert.setLong(4, units[i]);
            insert.addBatch();
            units[i] = 0;
            if (++queued == 512) {
                insert.executeBatch();
                queued = 0;
            }
        }
    }

    void flush() throws SQLException {
        queue();
        if (queued > 0) {
            insert.executeBatch();
            queued = 0;
        }
    }

    @Override
    public void close() throws SQLException {
        if (insert != null) insert.close();
    }
}
