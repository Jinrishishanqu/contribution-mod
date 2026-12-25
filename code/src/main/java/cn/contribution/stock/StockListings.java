package cn.contribution.stock;

import static cn.contribution.account.AccountService.uuidBytes;

import cn.contribution.industry.BuiltInIndustry;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

/** Shared listing projection. Only interactive quotes need the player's action keys. */
final class StockListings {
    private StockListings() {}

    private static final Pattern NUMBER = Pattern.compile("[0-9]{1,18}");
    private static final Map<String, String> INDUSTRIES = industryNames();

    private static Map<String, String> industryNames() {
        var names = new HashMap<String, String>();
        for (var industry : BuiltInIndustry.values())
            names.put("contribution:" + industry.path(), industry.displayName());
        return Map.copyOf(names);
    }

    // The projection is shared by the directory, symbol lookup and quote queries.
    private static final String LISTING =
            """
            SELECT s.stock_id, s.item_id, s.item_name, s.industry_id, s.price,
                   s.initial_price, s.status, COALESCE(p.quantity,0), s.listed_day,
                   sc.fair, sc.supply, sc.points24, sc.points168, sc.budget, COALESCE(p.eligible,0),
                   sc.business, cc.epoch_hour
            """;
    private static final String TABLES =
            """
            FROM stock_listing s
            LEFT JOIN stock_position p ON p.stock_id=s.stock_id AND p.player_uuid=?
            LEFT JOIN stock_company sc ON sc.stock_id=s.stock_id
            LEFT JOIN company_clock cc ON cc.singleton_id=1
            """;

    // Both joins use unique (player,stock,day,side) keys. Only eligible owners need
    // the denominator, which uses the (stock_id,quantity) index for open positions.
    private static final String STATE =
            """
            , s.high_price, s.low_price, p.bought_day, p.bought_quantity,
              b.stock_id IS NOT NULL, d.stock_id IS NOT NULL,
              CASE WHEN p.eligible>0 AND p.quantity>0 THEN
                  (SELECT SUM(LEAST(q.eligible,q.quantity)) FROM stock_position q
                   WHERE q.stock_id=s.stock_id AND q.quantity>0) END
            """;
    private static final String ACTIONS =
            """
            LEFT JOIN stock_trade b ON b.player_uuid=? AND b.stock_id=s.stock_id AND b.game_day=? AND b.side='BUY'
            LEFT JOIN stock_trade d ON d.player_uuid=? AND d.stock_id=s.stock_id AND d.game_day=? AND d.side='SELL'
            """;

    private static final String BASIC = LISTING + TABLES;
    private static final String QUOTED = LISTING + STATE + TABLES + ACTIONS;
    private static final String DIRECTORY =
            " WHERE s.status <> 'DELISTED' ORDER BY s.industry_id, s.item_name";

    record QuoteState(
            StockView.PriceRange range,
            String industryId,
            int boughtToday,
            boolean bought,
            boolean sold,
            Long eligibleTotal) {
        StockOrder quote(StockOrder.Window window, StockView.Listing listing, long industryValue) {
            return window.quote(listing, industryValue, boughtToday, bought, sold, eligibleTotal);
        }
    }

    record QuotedListing(StockView.Listing listing, QuoteState state) {}

    static List<StockView.Listing> directory(Connection c, UUID player) throws SQLException {
        try (var query = c.prepareStatement(BASIC + DIRECTORY)) {
            query.setBytes(1, uuidBytes(player));
            return readDirectory(query, 0, null);
        }
    }

    record Book(List<StockView.Listing> entries, Map<Long, QuoteState> states) {}

    static Book dashboard(Connection c, UUID player, long day) throws SQLException {
        try (var query = c.prepareStatement(QUOTED + DIRECTORY)) {
            bindQuote(query, player, day);
            var states = new HashMap<Long, QuoteState>();
            return new Book(readDirectory(query, day, states), states);
        }
    }

    private static List<StockView.Listing> readDirectory(
            PreparedStatement query, long day, Map<Long, QuoteState> states) throws SQLException {
        List<StockView.Listing> listings = new ArrayList<>();
        try (var rows = query.executeQuery()) {
            while (rows.next()) {
                var listing = listing(rows);
                listings.add(listing);
                if (states != null) states.put(listing.id(), quoteState(rows, day));
            }
        }
        return List.copyOf(listings);
    }

    static QuotedListing detail(Connection c, UUID player, String symbol, long day)
            throws SQLException {
        boolean numeric = NUMBER.matcher(symbol).matches();
        try (var query = c.prepareStatement(QUOTED + condition(numeric, false))) {
            bindQuote(query, player, day);
            bindSymbol(query, 6, symbol, numeric);
            try (var rows = query.executeQuery()) {
                return rows.next() ? new QuotedListing(listing(rows), quoteState(rows, day)) : null;
            }
        }
    }

    /** The caller holds the market and account locks. Never use a preview to authorize a trade. */
    static StockView.Listing tradable(Connection c, UUID player, String symbol)
            throws SQLException {
        boolean numeric = NUMBER.matcher(symbol).matches();
        try (var query = c.prepareStatement(BASIC + condition(numeric, true))) {
            query.setBytes(1, uuidBytes(player));
            bindSymbol(query, 2, symbol, numeric);
            try (var rows = query.executeQuery()) {
                return rows.next() ? listing(rows) : null;
            }
        }
    }

    private static String condition(boolean numeric, boolean activeOnly) {
        return " WHERE "
                + (numeric ? "s.stock_id = ?" : "(s.item_id = ? OR s.item_name = ?)")
                + (activeOnly ? " AND s.status <> 'DELISTED'" : "")
                + " ORDER BY s.stock_id DESC LIMIT 1";
    }

    private static void bindSymbol(
            PreparedStatement query, int param, String symbol, boolean numeric)
            throws SQLException {
        if (numeric) query.setLong(param, Long.parseLong(symbol));
        else {
            // item_id uses MySQL ascii_bin. A localized name must only reach utf8mb4 item_name.
            if (symbol.chars().allMatch(ch -> ch <= 127)) {
                query.setString(param, symbol.indexOf(':') >= 0 ? symbol : "minecraft:" + symbol);
            } else {
                query.setNull(param, java.sql.Types.VARCHAR);
            }
            query.setString(param + 1, symbol);
        }
    }

    private static void bindQuote(PreparedStatement query, UUID player, long day)
            throws SQLException {
        byte[] id = uuidBytes(player);
        query.setBytes(1, id);
        query.setBytes(2, id);
        query.setLong(3, day);
        query.setBytes(4, id);
        query.setLong(5, day);
    }

    private static QuoteState quoteState(ResultSet rows, long day) throws SQLException {
        long total = rows.getLong(24);
        Long eligible = rows.wasNull() ? null : total;
        return new QuoteState(
                new StockView.PriceRange(rows.getInt(18), rows.getInt(19)),
                rows.getString(4),
                rows.getLong(20) == day ? rows.getInt(21) : 0,
                rows.getBoolean(22),
                rows.getBoolean(23),
                eligible);
    }

    private static StockView.Listing listing(ResultSet rows) throws SQLException {
        String industry = rows.getString(4);
        industry = INDUSTRIES.getOrDefault(industry, industry);
        return new StockView.Listing(
                rows.getLong(1),
                rows.getString(2),
                rows.getString(3),
                industry,
                rows.getInt(5),
                rows.getInt(6),
                rows.getString(7),
                rows.getInt(8),
                rows.getLong(9),
                rows.getObject(10) == null
                        ? null
                        : new StockView.Company(
                                rows.getInt(10),
                                rows.getInt(11),
                                rows.getInt(12),
                                rows.getInt(13),
                                rows.getInt(14),
                                rows.getInt(15),
                                rows.getString(16),
                                rows.getLong(17)));
    }
}
