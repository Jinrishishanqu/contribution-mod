package cn.contribution.stock;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;

/** Market-state lock serializes conversion, hourly closes, trades and bot reclassification. */
public final class CompanyMarket {
    private CompanyMarket() {}

    static long utcHour(java.sql.ResultSet rows, int index) throws SQLException {
        return rows.getTimestamp(
                                index,
                                java.util.Calendar.getInstance(
                                        java.util.TimeZone.getTimeZone("UTC")))
                        .toInstant()
                        .getEpochSecond()
                / 3600;
    }

    static long now(Connection c) throws SQLException {
        try (var query = c.prepareStatement("SELECT CURRENT_TIMESTAMP(6)");
                var rows = query.executeQuery()) {
            rows.next();
            return utcHour(rows, 1);
        }
    }

    static long hour(Connection c) throws SQLException {
        try (var query =
                        c.prepareStatement(
                                "SELECT epoch_hour FROM company_clock WHERE singleton_id=1");
                var rows = query.executeQuery()) {
            return rows.next() ? rows.getLong(1) : -1;
        }
    }

    /** Only company_clock contains UTC epoch hours. Preserve the uninitialized sentinel. */
    static long quoteDay(Connection c) throws SQLException {
        return Math.floorDiv(hour(c), 24);
    }

    static List<StockView.News> news(Connection c, long clock) throws SQLException {
        return news(c, clock, hour(c));
    }

    static List<StockView.News> news(Connection c, long clock, long companyHour)
            throws SQLException {
        return companyHour < 0
                ? StockSwanService.news(c, clock)
                : CompanyLedger.news(c, clock + 1200);
    }

    static boolean readyForSwitch(Connection c, long pending) throws SQLException {
        if (pending != Long.MAX_VALUE) return false;
        try (var query =
                        c.prepareStatement(
                                "SELECT 1 FROM stock_swan_candidate WHERE effect_day IS NOT NULL"
                                        + " AND applied_day IS NULL LIMIT 1");
                var rows = query.executeQuery()) {
            return !rows.next();
        }
    }

    static boolean refresh(Connection c, long gameDay, long epochHour) throws SQLException {
        long previous = hour(c);
        if (previous == epochHour) return false;
        if (previous < 0) {
            try (var query =
                    c.prepareStatement(
                            "INSERT INTO stock_conversion (stock_id, player_uuid, quantity,"
                                + " bought_day, bought_quantity, price, game_day, converted_at)"
                                + " SELECT"
                                + " p.stock_id,p.player_uuid,p.quantity,p.bought_day,p.bought_quantity,s.price,?,CURRENT_TIMESTAMP(6)"
                                + " FROM stock_position p JOIN stock_listing s ON"
                                + " s.stock_id=p.stock_id WHERE s.status <> 'DELISTED' AND"
                                + " p.quantity>0")) {
                query.setLong(1, gameDay);
                query.executeUpdate();
            }
            StockSettlement.redeemLegacy(c, gameDay);
        }
        CompanyLedger.refresh(c, epochHour);
        return previous < 0;
    }

    static void changeSupply(Connection c, long id, int delta, long hour) throws SQLException {
        int fair;
        int supply;
        int previous;
        try (var query =
                c.prepareStatement(
                        "SELECT fair,supply FROM stock_company WHERE stock_id=? FOR UPDATE")) {
            query.setLong(1, id);
            try (var rows = query.executeQuery()) {
                if (!rows.next()) throw new SQLException("Company not found");
                fair = rows.getInt(1);
                previous = rows.getInt(2);
                supply = Math.addExact(previous, delta);
            }
        }
        int premium = CompanyPricing.premium(supply);
        try (var update =
                c.prepareStatement("UPDATE stock_company SET supply=? WHERE stock_id=?")) {
            update.setInt(1, supply);
            update.setLong(2, id);
            update.executeUpdate();
        }
        // A trade inside a price step changes future orders, but not the current mark or candle.
        if (premium == CompanyPricing.premium(previous)) return;
        int price = fair + premium;
        MarketTape.observe(c, id, hour, price, fair, false);
        try (var update =
                c.prepareStatement(
                        "UPDATE stock_listing SET price=?, high_price=GREATEST(high_price,?),"
                                + " low_price=LEAST(low_price,?) WHERE stock_id=?")) {
            update.setInt(1, price);
            update.setInt(2, price);
            update.setInt(3, price);
            update.setLong(4, id);
            update.executeUpdate();
        }
        try (var update =
                c.prepareStatement(
                        "UPDATE stock_daily_price SET price=? WHERE stock_id=? AND game_day=?")) {
            update.setInt(1, price);
            update.setLong(2, id);
            update.setLong(3, hour / 24);
            update.executeUpdate();
            MarketJournal.alerts(c, hour, id);
        }
    }

    /** Caller already holds the market and company-clock locks and deletes the positions. */
    public static void removeBotSupply(Connection c, byte[] player) throws SQLException {
        long current = hour(c);
        try (var query =
                c.prepareStatement(
                        "SELECT p.stock_id,p.quantity FROM stock_position p JOIN stock_company s ON"
                            + " s.stock_id=p.stock_id WHERE p.player_uuid=? AND p.quantity>0")) {
            query.setBytes(1, player);
            try (var rows = query.executeQuery()) {
                while (rows.next()) changeSupply(c, rows.getLong(1), -rows.getInt(2), current);
            }
        }
    }
}
