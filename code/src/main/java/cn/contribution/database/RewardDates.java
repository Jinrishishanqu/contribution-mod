package cn.contribution.database;

import cn.contribution.ContributionMod;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

/** JDBC DATE is a calendar day. Bind LocalDate directly, independent of the host timezone. */
public record RewardDates(int storageShiftDays) {
    static final RewardDates STANDARD = new RewardDates(0);

    public RewardDates {
        if (storageShiftDays != 0 && storageShiftDays != -1)
            throw new IllegalArgumentException("Invalid calendar offset");
    }

    public LocalDate store(LocalDate day) {
        return day.plusDays(storageShiftDays);
    }

    public LocalDate read(ResultSet row, int column) throws SQLException {
        LocalDate day = row.getObject(column, LocalDate.class);
        return day == null ? null : day.minusDays(storageShiftDays);
    }

    static RewardDates embedded(Connection connection) throws SQLException {
        try (var query = connection.createStatement();
                var result =
                        query.executeQuery(
                                "SELECT storage_shift_days FROM checkin_calendar WHERE"
                                        + " singleton_id=1")) {
            if (!result.next()) throw new SQLException("Missing check-in calendar");
            int shift = result.getInt(1);
            if (!result.wasNull()) return new RewardDates(shift);
        }
        // Only old nonempty H2 stores need this. Reproduce the previous binding on the
        // original UTC session once, then pin it across host changes and restarts.
        LocalDate probe = LocalDate.now();
        RewardDates dates;
        try (var query = connection.prepareStatement("SELECT CAST(? AS DATE)")) {
            query.setDate(1, java.sql.Date.valueOf(probe));
            try (var row = query.executeQuery()) {
                row.next();
                dates =
                        new RewardDates(
                                Math.toIntExact(
                                        ChronoUnit.DAYS.between(
                                                probe, row.getObject(1, LocalDate.class))));
            }
        }
        try (var update =
                connection.prepareStatement(
                        "UPDATE checkin_calendar SET storage_shift_days=? WHERE singleton_id=1 AND"
                                + " storage_shift_days IS NULL")) {
            update.setInt(1, dates.storageShiftDays());
            if (update.executeUpdate() != 1)
                throw new SQLException("Conflicting check-in calendar initialization");
        }
        ContributionMod.LOGGER.info(
                "Preserving legacy H2 check-in calendar (storage shift {} days). Existing claims"
                        + " were not modified.",
                dates.storageShiftDays());
        return dates;
    }
}
