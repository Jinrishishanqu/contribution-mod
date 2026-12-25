package cn.contribution.monthly;

import cn.contribution.account.AccountService;
import cn.contribution.chronicle.ChronicleService;

import java.sql.*;
import java.time.*;
import java.util.UUID;

/** Invoked in StatisticsService's existing transaction, after journal replay validation. */
public final class MonthlyBuild implements AutoCloseable {
    private final int key;
    private final PreparedStatement write;

    public MonthlyBuild(Connection c, String zone) throws SQLException {
        key =
                MonthlyService.key(
                        YearMonth.from(
                                Instant.ofEpochSecond(ChronicleService.time(c))
                                        .atZone(ZoneId.of(zone))));
        write =
                c.prepareStatement(
                        "INSERT INTO"
                            + " monthly_build(player_uuid,month_key,industry_id,placed,mined,points)"
                            + " VALUES (?,?,?,?,?,?) ON DUPLICATE KEY UPDATE"
                            + " placed=placed+VALUES(placed),"
                            + " mined=mined+VALUES(mined),points=points+VALUES(points)");
    }

    public void blocks(UUID player, long placed, long mined) throws SQLException {
        if (placed != 0 || mined != 0) add(player, "", placed, mined, 0);
    }

    public void industry(UUID player, String path, long progress) throws SQLException {
        if (progress > 0) add(player, path, 0, 0, progress);
    }

    private void add(UUID player, String industry, long placed, long mined, long points)
            throws SQLException {
        write.setBytes(1, AccountService.uuidBytes(player));
        write.setInt(2, key);
        write.setString(3, industry);
        write.setLong(4, placed);
        write.setLong(5, mined);
        write.setLong(6, points);
        write.addBatch();
    }

    public void flush() throws SQLException {
        write.executeBatch();
    }

    @Override
    public void close() throws SQLException {
        write.close();
    }
}
