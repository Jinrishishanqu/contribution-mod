package cn.contribution.stock;

import static cn.contribution.account.AccountService.uuidBytes;

import cn.contribution.stock.StockListings.QuoteState;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** The caller owns the transaction. Never keep a player's quote across requests. */
final class StockQueries {
    private StockQueries() {}

    private record MarketClock(
            long day,
            long clockDay,
            int time,
            boolean fresh,
            long hour,
            Integer balance,
            long remainingBuy) {
        long tradeDay() {
            return hour < 0 ? day : hour;
        }

        long chartDay() {
            return hour < 0 ? day : hour / 24;
        }
    }

    // The account, rolling quota and clock share one read. A missing account still has a
    // market clock and must remain distinguishable from a zero-balance account.
    private static MarketClock marketClock(Connection connection, UUID player) throws SQLException {
        try (var query =
                connection.prepareStatement(
                        "SELECT game_day, observed_day, observed_time, observed_at >"
                                + " CURRENT_TIMESTAMP(6) - INTERVAL '5' SECOND,"
                                + " COALESCE(cc.epoch_hour,-1), CURRENT_TIMESTAMP(6),a.balance,("
                                + StockTrading.PURCHASED_24H
                                + ") FROM stock_market_state m LEFT JOIN company_clock cc ON"
                                + " cc.singleton_id=m.singleton_id LEFT JOIN contribution_account a"
                                + " ON a.player_uuid=? WHERE m.singleton_id=1")) {
            byte[] id = uuidBytes(player);
            query.setBytes(1, id);
            query.setBytes(2, id);
            try (var rows = query.executeQuery()) {
                rows.next();
                long day = rows.getLong(1), observed = rows.getLong(2), hour = rows.getLong(5);
                int time = rows.getInt(3);
                boolean fresh = rows.getBoolean(4);
                if (hour >= 0)
                    fresh &=
                            day >= 2
                                    && day <= (time < 2000 ? observed - 1 : observed)
                                    && hour == CompanyMarket.utcHour(rows, 6);
                int balance = rows.getInt(7);
                return new MarketClock(
                        day,
                        observed,
                        time,
                        fresh,
                        hour,
                        rows.wasNull() ? null : balance,
                        StockTrading.remaining(rows.getLong(8)));
            }
        }
    }

    private static Map<Long, StockOrder> orders(
            StockView.Market market, Integer balance, Map<Long, QuoteState> states) {
        long total = 0;
        var industries = new HashMap<String, Long>();
        for (var listing : market.listings()) {
            if (listing.owned() <= 0) continue;
            long value = (long) listing.price() * listing.owned();
            total += value;
            industries.merge(states.get(listing.id()).industryId(), value, Long::sum);
        }
        var window =
                new StockOrder.Window(
                        market.day(),
                        market.clockDay(),
                        market.clockTime(),
                        market.clockFresh(),
                        balance,
                        market.remainingBuy(),
                        total);
        var orders = new HashMap<Long, StockOrder>();
        for (var listing : market.listings()) {
            var state = states.get(listing.id());
            orders.put(
                    listing.id(),
                    state.quote(window, listing, industries.getOrDefault(state.industryId(), 0L)));
        }
        return orders;
    }

    // A direct detail request needs only this player's open positions, not the whole dashboard.
    private static StockOrder detailOrder(
            Connection connection,
            UUID player,
            MarketClock clock,
            StockView.Listing listing,
            QuoteState state)
            throws SQLException {
        long total = 0, industryValue = 0;
        try (var query =
                connection.prepareStatement(
                        "SELECT s.industry_id,s.price,p.quantity FROM stock_position p JOIN"
                            + " stock_listing s ON s.stock_id=p.stock_id WHERE p.player_uuid=? AND"
                            + " p.quantity>0 AND s.status<>'DELISTED'")) {
            query.setBytes(1, uuidBytes(player));
            try (var rows = query.executeQuery()) {
                while (rows.next()) {
                    long value = rows.getLong(2) * rows.getLong(3);
                    total += value;
                    if (state.industryId().equals(rows.getString(1))) industryValue += value;
                }
            }
        }
        var window =
                new StockOrder.Window(
                        clock.day(),
                        clock.clockDay(),
                        clock.time(),
                        clock.fresh(),
                        clock.balance(),
                        clock.remainingBuy(),
                        total);
        return state.quote(window, listing, industryValue);
    }

    static StockView.Market market(Connection connection, UUID player) throws SQLException {
        var clock = marketClock(connection, player);
        return market(connection, clock, StockListings.directory(connection, player));
    }

    private static StockView.Market market(
            Connection connection, MarketClock clock, List<StockView.Listing> listings)
            throws SQLException {
        return new StockView.Market(
                clock.chartDay(),
                clock.time(),
                listings,
                clock.clockDay(),
                clock.time(),
                clock.fresh(),
                clock.remainingBuy(),
                StockSignal.board(connection, clock.day()));
    }

    static StockView.Dashboard dashboard(Connection connection, UUID player) throws SQLException {
        var clock = marketClock(connection, player);
        var book = StockListings.dashboard(connection, player, clock.tradeDay());
        var market = market(connection, clock, book.entries());
        var states = book.states();
        Map<Long, List<StockView.PricePoint>> curves = new HashMap<>();
        var ranges = new HashMap<Long, StockView.PriceRange>();
        states.forEach(
                (id, state) -> {
                    curves.put(id, new ArrayList<>());
                    ranges.put(id, state.range());
                });
        try (PreparedStatement query =
                connection.prepareStatement(
                        "SELECT p.stock_id, p.game_day, p.price FROM stock_daily_price"
                                + " p JOIN stock_listing s ON s.stock_id = p.stock_id WHERE"
                                + " s.status <> 'DELISTED' AND p.game_day >= ? ORDER BY"
                                + " p.stock_id, p.game_day")) {
            query.setLong(1, Math.max(0, market.day() - 29));
            try (ResultSet rows = query.executeQuery()) {
                while (rows.next()) {
                    List<StockView.PricePoint> points = curves.get(rows.getLong(1));
                    if (points != null)
                        points.add(new StockView.PricePoint(rows.getLong(2), rows.getInt(3)));
                }
            }
        }
        var directions = new HashMap<Long, Integer>();
        var flat = new ArrayList<Long>();
        for (var listing : market.listings()) {
            int direction = StockChart.lastMovement(curves.get(listing.id()));
            directions.put(listing.id(), direction);
            if (direction == 0) flat.add(listing.id());
        }
        if (!flat.isEmpty()) earlierDirections(connection, flat, directions);
        var balance = clock.balance();
        return new StockView.Dashboard(
                market,
                curves,
                ranges,
                StockPositions.portfolio(connection, player, market, balance),
                directions,
                market.clockFresh() || clock.hour() >= 0
                        ? CompanyMarket.news(
                                connection,
                                market.clockDay() * 24_000 + market.clockTime(),
                                clock.hour())
                        : List.of(),
                orders(market, balance, states));
    }

    static StockView.Detail detail(Connection connection, UUID player, String symbol, int days)
            throws SQLException {
        var clock = marketClock(connection, player);
        var row = StockListings.detail(connection, player, symbol, clock.tradeDay());
        if (row == null) return null;
        var listing = row.listing();
        var state = row.state();
        var order = detailOrder(connection, player, clock, listing, state);
        List<StockView.PricePoint> prices = new ArrayList<>();
        try (PreparedStatement query =
                connection.prepareStatement(
                        "SELECT game_day, price FROM stock_daily_price WHERE stock_id ="
                                + " ? ORDER BY game_day DESC LIMIT 361")) {
            query.setLong(1, listing.id());
            try (ResultSet rows = query.executeQuery()) {
                while (rows.next())
                    prices.add(new StockView.PricePoint(rows.getLong(1), rows.getInt(2)));
            }
        }
        java.util.Collections.reverse(prices);
        Map<Integer, StockView.PriceTrend> trends = new HashMap<>();
        for (int span : new int[] {7, 30, 360})
            if (prices.size() > span) {
                int old = prices.get(prices.size() - 1 - span).price();
                int change = listing.price() - old;
                trends.put(
                        span,
                        new StockView.PriceTrend(
                                span, change, old == 0 ? 0 : change * 100.0 / old));
            }
        List<StockView.PricePoint> displayed =
                days == -1
                        ? (prices.size() < 361
                                ? List.copyOf(prices)
                                : allHistory(connection, listing.id()))
                        : List.copyOf(
                                prices.subList(Math.max(0, prices.size() - days), prices.size()));
        int direction = StockChart.lastMovement(prices);
        // A flat, fully loaded history cannot hide a prior move. If the listing and
        // last close differ, the latest close is already the first different price.
        if (direction == 0 && !prices.isEmpty()) {
            direction = Integer.compare(listing.price(), prices.getLast().price());
            if (direction == 0 && prices.size() == 361)
                direction = lastMovementDirection(connection, listing.id(), listing.price());
        }
        int previousPrice =
                prices.size() >= 2 ? prices.get(prices.size() - 2).price() : listing.price();
        return new StockView.Detail(
                listing,
                displayed,
                days,
                state.range(),
                StockPositions.positionInfo(connection, player, listing.id()),
                Map.copyOf(trends),
                direction,
                previousPrice,
                order);
    }

    private static List<StockView.PricePoint> allHistory(Connection connection, long stockId)
            throws SQLException {
        int count;
        try (PreparedStatement query =
                connection.prepareStatement(
                        "SELECT COUNT(*) FROM stock_daily_price WHERE stock_id = ?")) {
            query.setLong(1, stockId);
            try (ResultSet rows = query.executeQuery()) {
                rows.next();
                count = rows.getInt(1);
            }
        }
        StockChart.ExtremaSampler sample = new StockChart.ExtremaSampler(count, 512);
        try (PreparedStatement query =
                connection.prepareStatement(
                        "SELECT game_day, price FROM stock_daily_price WHERE stock_id = ? ORDER BY"
                                + " game_day")) {
            query.setLong(1, stockId);
            try (ResultSet rows = query.executeQuery()) {
                while (rows.next())
                    sample.accept(new StockView.PricePoint(rows.getLong(1), rows.getInt(2)));
            }
        }
        return sample.finish();
    }

    /** One round trip for all flat sparklines. Each correlated lookup stops at the first change. */
    private static void earlierDirections(
            Connection connection, List<Long> ids, Map<Long, Integer> directions)
            throws SQLException {
        String sql =
                "SELECT s.stock_id,s.price,(SELECT p.price FROM stock_daily_price p WHERE"
                    + " p.stock_id=s.stock_id AND p.price<>s.price ORDER BY p.game_day DESC LIMIT"
                    + " 1) FROM stock_listing s WHERE s.stock_id IN ("
                        + String.join(",", java.util.Collections.nCopies(ids.size(), "?"))
                        + ")";
        try (var query = connection.prepareStatement(sql)) {
            for (int i = 0; i < ids.size(); i++) query.setLong(i + 1, ids.get(i));
            try (var rows = query.executeQuery()) {
                while (rows.next()) {
                    int previous = rows.getInt(3);
                    if (!rows.wasNull())
                        directions.put(rows.getLong(1), Integer.compare(rows.getInt(2), previous));
                }
            }
        }
    }

    private static int lastMovementDirection(Connection connection, long stockId, int price)
            throws SQLException {
        try (PreparedStatement query =
                connection.prepareStatement(
                        "SELECT price FROM stock_daily_price WHERE stock_id = ? AND price <> ? "
                                + "ORDER BY game_day DESC LIMIT 1")) {
            query.setLong(1, stockId);
            query.setInt(2, price);
            try (ResultSet rows = query.executeQuery()) {
                return rows.next() ? Integer.compare(price, rows.getInt(1)) : 0;
            }
        }
    }
}
