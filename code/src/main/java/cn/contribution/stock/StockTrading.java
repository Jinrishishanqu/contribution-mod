package cn.contribution.stock;

import static cn.contribution.account.AccountService.uuidBytes;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.UUID;

/** Shared quote and inventory limits. Only the authoritative transaction approves a buy. */
public final class StockTrading {
    public static final int MAX_24H_BUY = 300;
    public static final int MAX_PORTFOLIO = 600;
    public static final int MAX_INDUSTRY = 200;
    public static final int MAX_SHARES = 10_000;

    private StockTrading() {}

    /** The accounting day starts at 08:00. Retirement closes at 14:00 on that same day. */
    public static boolean canTrade(String status, int time) {
        return time >= 0
                && time < 24_000
                && ("ACTIVE".equals(status)
                        || ("RETIRING".equals(status) && time >= 2000 && time < 8000));
    }

    static boolean canTrade(StockView.Listing listing, int time) {
        if (listing.report() != null && listing.report().project())
            return "ACTIVE".equals(listing.status()) || "RETIRING".equals(listing.status());
        return canTrade(listing.status(), time);
    }

    /** Nearest whole point, half up. A positive sale always costs at least one point. */
    public static long fee(boolean buy, long gross) {
        if (gross < 0) throw new IllegalArgumentException("Negative trade amount");
        if (buy || gross == 0) return 0;
        return Math.max(1L, gross / 50 + (gross % 50 >= 25 ? 1 : 0));
    }

    /** Shared by the quote snapshot and the independent, locked buy check. */
    static final String PURCHASED_24H =
            "SELECT COALESCE(SUM(gross),0) FROM stock_trade WHERE player_uuid = ? AND"
                    + " side = 'BUY' AND created_at > CURRENT_TIMESTAMP(6) - INTERVAL '24' HOUR";

    static long remaining(long spent) {
        return Math.max(0L, MAX_24H_BUY - spent);
    }

    /** Gross purchases only, independent of sales, retirements and the in-game calendar. */
    static long remaining(Connection connection, UUID player) throws SQLException {
        try (var query = connection.prepareStatement(PURCHASED_24H)) {
            query.setBytes(1, uuidBytes(player));
            try (var rows = query.executeQuery()) {
                rows.next();
                return remaining(rows.getLong(1));
            }
        }
    }

    /** Runs while holding the market and account locks. Compare stable SQL industry IDs. */
    static String buyFailure(Connection connection, UUID player, long stockId, long gross)
            throws SQLException {
        return buyFailure(connection, player, stockId, gross, gross);
    }

    static String buyFailure(
            Connection connection, UUID player, long stockId, long gross, long markIncrease)
            throws SQLException {
        BuyLimit limit = buyLimit(connection, player, stockId, gross, markIncrease);
        return limit == null ? null : limit.message();
    }

    /** Keep the accounting reason stable even when the player-facing wording changes. */
    record BuyLimit(String code, String message) {}

    static BuyLimit buyLimit(
            Connection connection, UUID player, long stockId, long gross, long markIncrease)
            throws SQLException {
        long budget = remaining(connection, player);
        if (gross > budget)
            return new BuyLimit(
                    "rolling_limit", "最近24小时买入上限为 " + MAX_24H_BUY + " 点，当前剩余 " + budget + " 点");
        try (var query =
                connection.prepareStatement(
                        "SELECT COALESCE(SUM(p.quantity * s.price),0), COALESCE(SUM(CASE WHEN"
                            + " s.industry_id = target.industry_id THEN p.quantity * s.price ELSE 0"
                            + " END),0) FROM stock_position p JOIN stock_listing s ON s.stock_id ="
                            + " p.stock_id JOIN stock_listing target ON target.stock_id = ? WHERE"
                            + " p.player_uuid = ? AND p.quantity > 0 AND s.status <> 'DELISTED'")) {
            query.setLong(1, stockId);
            query.setBytes(2, uuidBytes(player));
            try (var rows = query.executeQuery()) {
                rows.next();
                if (rows.getLong(1) + markIncrease > MAX_PORTFOLIO)
                    return new BuyLimit("portfolio_limit", "买入后总持仓市值不能超过 " + MAX_PORTFOLIO + " 点");
                if (rows.getLong(2) + markIncrease > MAX_INDUSTRY)
                    return new BuyLimit("industry_limit", "买入后同行业持仓市值不能超过 " + MAX_INDUSTRY + " 点");
            }
        }
        return null;
    }
}
