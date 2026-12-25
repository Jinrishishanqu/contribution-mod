package cn.contribution.stock;

import java.sql.Connection;
import java.sql.SQLException;

/** Called under the stock-market lock. Never reconstruct intraday observations from daily marks. */
final class MarketTape {
    private MarketTape() {}

    static void observe(Connection c, long id, long hour, int price, int fair, boolean opening)
            throws SQLException {
        try (var q =
                c.prepareStatement(
                        "INSERT INTO"
                            + " stock_candle(stock_id,quote_day,open_price,high_price,low_price,close_price,fair_close,complete_open)"
                            + " VALUES(?,?,?,?,?,?,?,?) ON DUPLICATE KEY UPDATE"
                            + " high_price=GREATEST(high_price,VALUES(high_price)),"
                            + "low_price=LEAST(low_price,VALUES(low_price)),close_price=VALUES(close_price),"
                            + "fair_close=VALUES(fair_close)")) {
            q.setLong(1, id);
            q.setLong(2, hour / 24);
            for (int i = 3; i <= 6; i++) q.setInt(i, price);
            q.setInt(7, fair);
            q.setBoolean(8, opening);
            q.executeUpdate();
        }
    }
}
