package cn.contribution.stock;

import java.sql.*;
import java.time.LocalDate;
import java.util.*;

/** On-demand projections. All ranges are inclusive UTC dates, never Minecraft days. */
public final class StockAnalysis {
    private StockAnalysis() {}

    public static final int WINDOW = 30;

    public record Bar(
            long day,
            int open,
            int high,
            int low,
            int close,
            int fair,
            long volume,
            int dividend,
            int events) {
        public boolean complete() {
            return open > 0;
        }
    }

    public record Chart(
            long id,
            String name,
            int days,
            int page,
            int pages,
            long first,
            long last,
            double cost,
            List<Bar> bars) {}

    public record Line(long id, String name, long listed, List<Integer> prices) {
        public int firstIndex() {
            for (int i = 0; i < prices.size(); i++) if (prices.get(i) > 0) return i;
            return -1;
        }

        public int lastIndex() {
            for (int i = prices.size() - 1; i >= 0; i--) if (prices.get(i) > 0) return i;
            return -1;
        }

        public Double change() {
            int left = firstIndex(), right = lastIndex();
            return left >= 0 && right > left
                    ? 100.0 * (prices.get(right) - prices.get(left)) / prices.get(left)
                    : null;
        }
    }

    public record Comparison(
            int days, long first, long last, List<Line> lines, List<Long> requested) {
        public String filter() {
            return requested.isEmpty()
                    ? ""
                    : " "
                            + requested.stream()
                                    .map(String::valueOf)
                                    .collect(java.util.stream.Collectors.joining(","));
        }
    }

    static Chart chart(Connection c, UUID owner, long stock, int days, int page)
            throws SQLException {
        checkDays(days);
        String name;
        long listed;
        long latest = CompanyMarket.quoteDay(c);
        if (latest < 0) return null;
        try (var q =
                c.prepareStatement(
                        "SELECT l.item_name,l.listed_day,l.last_price_day FROM stock_listing l JOIN"
                                + " stock_company f ON f.stock_id=l.stock_id WHERE l.stock_id=?")) {
            q.setLong(1, stock);
            try (var r = q.executeQuery()) {
                if (!r.next()) return null;
                name = r.getString(1);
                listed = r.getLong(2);
                latest = Math.min(latest, r.getLong(3));
            }
        }
        long earliest = Math.max(listed, latest - days + 1);
        int pages = Math.max(1, Math.ceilDiv((int) (latest - earliest + 1), WINDOW));
        page = Math.clamp(page, 1, pages);
        long last = latest - (page - 1) * WINDOW, first = Math.max(earliest, last - WINDOW + 1);
        var volume = new HashMap<Long, Long>();
        var dividends = new HashMap<Long, Integer>();
        try (var q =
                c.prepareStatement(
                        "SELECT game_day,SUM(quantity) FROM stock_trade WHERE stock_id=? AND"
                                + " game_day BETWEEN ? AND ? AND side IN ('BUY','SELL') GROUP BY"
                                + " game_day")) {
            window(q, stock, first, last);
            try (var r = q.executeQuery()) {
                while (r.next()) volume.merge(r.getLong(1) / 24, r.getLong(2), Long::sum);
            }
        }
        try (var q =
                c.prepareStatement(
                        "SELECT week_end,distributed FROM market_payout WHERE stock_id=?"
                                + " AND week_end BETWEEN ? AND ? AND distributed>0")) {
            window(q, stock, first, last);
            try (var r = q.executeQuery()) {
                while (r.next()) dividends.put(r.getLong(1) / 24, r.getInt(2));
            }
        }
        var events = new HashMap<Long, Integer>();
        for (var event : CompanyEvents.range(c, stock, first, last))
            events.merge(event.seconds() / 86400, 1, Integer::sum);
        var bars = new ArrayList<Bar>();
        try (var q =
                c.prepareStatement(
                        "SELECT"
                            + " d.game_day,d.price,x.open_price,x.high_price,x.low_price,x.close_price,x.fair_close,x.complete_open"
                            + " FROM stock_daily_price d LEFT JOIN stock_candle x ON"
                            + " x.stock_id=d.stock_id AND x.quote_day=d.game_day WHERE d.stock_id=?"
                            + " AND d.game_day BETWEEN ? AND ? ORDER BY d.game_day")) {
            q.setLong(1, stock);
            q.setLong(2, first);
            q.setLong(3, last);
            try (var r = q.executeQuery()) {
                while (r.next()) {
                    long day = r.getLong(1);
                    boolean current = r.getInt(6) == r.getInt(2);
                    boolean full = current && r.getBoolean(8);
                    bars.add(
                            new Bar(
                                    day,
                                    full ? r.getInt(3) : 0,
                                    full ? r.getInt(4) : 0,
                                    full ? r.getInt(5) : 0,
                                    r.getInt(2),
                                    current ? r.getInt(7) : 0,
                                    volume.getOrDefault(day, 0L),
                                    dividends.getOrDefault(day, 0),
                                    events.getOrDefault(day, 0)));
                }
            }
        }
        var position = StockPositions.positionInfo(c, owner, stock);
        double cost =
                position.quantity() > 0 ? (double) position.costBasis() / position.quantity() : 0;
        return new Chart(stock, name, days, page, pages, first, last, cost, List.copyOf(bars));
    }

    private static void window(PreparedStatement q, long stock, long first, long last)
            throws SQLException {
        q.setLong(1, stock);
        q.setLong(2, first * 24);
        q.setLong(3, last * 24 + 23);
    }

    static Comparison compare(Connection c, int days, List<Long> ids) throws SQLException {
        checkDays(days);
        if (ids.size() > 12) throw new IllegalArgumentException("最多比较 12 家公司");
        long last = CompanyMarket.quoteDay(c);
        if (last < 0) return new Comparison(days, -1, -1, List.of(), List.copyOf(ids));
        long first = last - days + 1;
        String filter =
                ids.isEmpty()
                        ? "l.status<>'DELISTED'"
                        : "l.stock_id IN ("
                                + String.join(",", Collections.nCopies(ids.size(), "?"))
                                + ")";
        var lines = new ArrayList<Line>();
        try (var q =
                c.prepareStatement(
                        "SELECT l.stock_id,l.item_name,l.listed_day,p.game_day,p.price FROM"
                            + " stock_listing l JOIN stock_company f ON f.stock_id=l.stock_id LEFT"
                            + " JOIN stock_daily_price p ON p.stock_id=l.stock_id AND p.game_day"
                            + " BETWEEN ? AND ? WHERE "
                                + filter
                                + " ORDER BY l.stock_id,p.game_day")) {
            q.setLong(1, first);
            q.setLong(2, last);
            for (int i = 0; i < ids.size(); i++) q.setLong(i + 3, ids.get(i));
            try (var r = q.executeQuery()) {
                Line current = null;
                while (r.next()) {
                    long id = r.getLong(1);
                    if (current == null || current.id() != id) {
                        current =
                                new Line(
                                        id,
                                        r.getString(2),
                                        r.getLong(3),
                                        new ArrayList<>(Collections.nCopies(days, 0)));
                        lines.add(current);
                    }
                    long d = r.getLong(4);
                    if (!r.wasNull()) current.prices.set((int) (d - first), r.getInt(5));
                }
            }
        }
        return new Comparison(days, first, last, List.copyOf(lines), List.copyOf(ids));
    }

    private static void checkDays(int days) {
        if (days < 1 || days > 360) throw new IllegalArgumentException("区间为 1 至 360 个自然日");
    }

    public static String date(long day) {
        return LocalDate.ofEpochDay(day).toString();
    }

    public static String percent(Double value) {
        return value == null ? "样本不足" : String.format(Locale.ROOT, "%+.2f%%", value);
    }
}
