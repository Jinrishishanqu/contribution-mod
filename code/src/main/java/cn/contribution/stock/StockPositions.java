package cn.contribution.stock;

import static cn.contribution.account.AccountService.uuidBytes;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Reconstructs a player's historical basis and realized returns from committed trades. */
final class StockPositions {
    private StockPositions() {}

    static StockView.Portfolio portfolio(
            Connection connection, UUID player, StockView.Market market, Integer balance)
            throws SQLException {
        Map<Long, StockView.PositionInfo> positions = loadBasis(connection, player, null);
        long value = 0;
        long cost = 0;
        for (StockView.Listing listing : market.listings()) {
            StockView.PositionInfo position = positions.get(listing.id());
            if (listing.owned() == 0) continue;
            value += (long) listing.price() * listing.owned();
            if (position != null) cost += position.costBasis();
        }
        long realized =
                positions.values().stream().mapToLong(StockView.PositionInfo::realizedProfit).sum();
        return new StockView.Portfolio(
                balance == null ? 0 : balance, value, cost, value - cost, realized, positions);
    }

    static StockView.PositionInfo positionInfo(Connection connection, UUID player, long stockId)
            throws SQLException {
        return loadBasis(connection, player, stockId)
                .getOrDefault(stockId, new StockView.PositionInfo(0, 0, -1, -1, 0, 0));
    }

    /** Weighted-average acquisition cost, including purchase fees; no main-thread history scan. */
    private static Map<Long, StockView.PositionInfo> loadBasis(
            Connection connection, UUID player, Long stockId) throws SQLException {
        Map<Long, Basis> basis = new HashMap<>();
        boolean hasLegacyTrades = false;
        String sql =
                "SELECT t.stock_id,t.game_day,t.side,t.quantity,t.price,t.account_delta,sc.stock_id"
                        + " IS NOT NULL FROM stock_trade t LEFT JOIN stock_company sc ON"
                        + " sc.stock_id=t.stock_id WHERE t.player_uuid=?"
                        + (stockId == null ? "" : " AND t.stock_id = ?")
                        + " ORDER BY t.stock_id, CASE WHEN t.side='EXIT' THEN 1 ELSE 0 END,"
                        + " t.created_at, t.trade_id";
        try (PreparedStatement query = connection.prepareStatement(sql)) {
            query.setBytes(1, uuidBytes(player));
            if (stockId != null) query.setLong(2, stockId);
            try (ResultSet rows = query.executeQuery()) {
                // The SQL orders by stock first. Use one map insertion per symbol, even for
                // high-numbered projects whose IDs are outside the JVM's boxed Long cache.
                Basis value = null;
                long lastStock = 0;
                while (rows.next()) {
                    long id = rows.getLong(1);
                    if (value == null || lastStock != id) {
                        lastStock = id;
                        value = new Basis();
                        basis.put(id, value);
                    }
                    long day = rows.getLong(2);
                    boolean company = rows.getBoolean(7);
                    if (company) day /= 24;
                    else hasLegacyTrades = true;
                    String side = rows.getString(3);
                    int quantity = rows.getInt(4);
                    if ("BUY".equals(side)) {
                        if (value.quantity == 0) value.firstBuyDay = day;
                        value.quantity += quantity;
                        value.costBasis -= rows.getInt(6);
                        value.lastBuyDay = day;
                        value.lastBuyPrice = rows.getInt(5);
                    } else if (value.quantity > 0) {
                        long removed =
                                company
                                        ? value.costBasis * quantity / value.quantity
                                        : Math.min(
                                                value.costBasis,
                                                Math.round(
                                                        value.costBasis
                                                                * (quantity
                                                                        / (double)
                                                                                value.quantity)));
                        value.quantity -= quantity;
                        value.costBasis -= removed;
                        value.realizedProfit += rows.getInt(6) - removed;
                    }
                }
            }
        }
        if (basis.isEmpty()) return Map.of();
        // Project exits already have an EXIT trade. Only legacy item shares use stock_refund.
        if (hasLegacyTrades) applyRefunds(connection, player, stockId, basis);
        Map<Long, StockView.PositionInfo> result = new HashMap<>();
        basis.forEach(
                (id, value) ->
                        result.put(
                                id,
                                new StockView.PositionInfo(
                                        value.quantity,
                                        value.costBasis,
                                        value.firstBuyDay,
                                        value.lastBuyDay,
                                        value.lastBuyPrice,
                                        value.realizedProfit)));
        return Map.copyOf(result);
    }

    private static void applyRefunds(
            Connection connection, UUID player, Long stockId, Map<Long, Basis> basis)
            throws SQLException {
        try (PreparedStatement query =
                connection.prepareStatement(
                        "SELECT stock_id, amount FROM stock_refund WHERE player_uuid = ? AND NOT"
                                + " EXISTS(SELECT 1 FROM stock_company sc WHERE"
                                + " sc.stock_id=stock_refund.stock_id)"
                                + (stockId == null ? "" : " AND stock_id = ?"))) {
            query.setBytes(1, uuidBytes(player));
            if (stockId != null) query.setLong(2, stockId);
            try (ResultSet rows = query.executeQuery()) {
                while (rows.next()) {
                    Basis value = basis.get(rows.getLong(1));
                    if (value == null) continue;
                    value.realizedProfit += rows.getLong(2) - value.costBasis;
                    value.quantity = 0;
                    value.costBasis = 0;
                }
            }
        }
    }

    private static final class Basis {
        int quantity;
        long costBasis;
        long firstBuyDay = -1;
        long lastBuyDay = -1;
        int lastBuyPrice;
        long realizedProfit;
    }
}
