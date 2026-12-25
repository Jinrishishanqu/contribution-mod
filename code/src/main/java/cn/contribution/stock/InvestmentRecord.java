package cn.contribution.stock;

import static cn.contribution.account.AccountService.uuidBytes;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.*;

/** Realized returns are measured after sale fees using the same weighted basis as the portfolio. */
public record InvestmentRecord(
        long realized,
        long floating,
        long fees,
        long drawdown,
        int trades,
        List<Long> curve,
        List<String> history) {
    private static final int HISTORY_SIZE = 6;

    private static final class Position {
        String name;
        long basis;
        int shares;
        int mark;
    }

    // Returns and drawdown need every trade in order, but the UI shows only the newest six.
    // Reuse six slots rather than formatting a date and a message for each row.
    private static final class HistoryLine {
        long day;
        String name;
        String label;
        int quantity;
        int delta;

        String format() {
            return java.time.LocalDate.ofEpochDay(day)
                    + " · "
                    + name
                    + " "
                    + label
                    + quantity
                    + " 股 · "
                    + (delta > 0 ? "+" : "")
                    + delta;
        }
    }

    static InvestmentRecord load(Connection c, UUID owner) throws SQLException {
        var positions = new HashMap<Long, Position>();
        var recent = new HistoryLine[HISTORY_SIZE];
        var curve = new ArrayDeque<Long>();
        long realized = 0, peak = 0, drawdown = 0, fees = 0, day = -1;
        int trades = 0;
        try (var q =
                c.prepareStatement(
                        "SELECT"
                            + " t.stock_id,t.game_day,t.side,t.quantity,t.account_delta,t.fee,l.price,l.item_name"
                            + " FROM stock_trade t JOIN stock_company f ON f.stock_id=t.stock_id"
                            + " JOIN stock_listing l ON l.stock_id=t.stock_id WHERE t.player_uuid=?"
                            + " ORDER BY t.game_day,t.created_at,t.trade_id")) {
            q.setBytes(1, uuidBytes(owner));
            try (var r = q.executeQuery()) {
                while (r.next()) {
                    var p = positions.computeIfAbsent(r.getLong(1), x -> new Position());
                    if (p.name == null) p.name = r.getString(8);
                    long current = r.getLong(2) / 24;
                    if (current != day && day >= 0) {
                        if (curve.size() >= 13) curve.removeFirst();
                        curve.addLast(realized);
                    }
                    day = current;
                    String side = r.getString(3);
                    int quantity = r.getInt(4), delta = r.getInt(5);
                    fees += r.getLong(6);
                    trades++;
                    p.mark = r.getInt(7);
                    String label = "买入";
                    if (side.equals("BUY")) {
                        p.basis -= delta;
                        p.shares += quantity;
                    } else {
                        if (p.shares < quantity || quantity < 1)
                            throw new SQLException("Invalid position in investor record");
                        long cost = p.basis * quantity / p.shares;
                        p.basis -= cost;
                        p.shares -= quantity;
                        realized += delta - cost;
                        label = side.equals("EXIT") ? "清算" : "卖出";
                        peak = Math.max(peak, realized);
                        drawdown = Math.max(drawdown, peak - realized);
                    }
                    int index = (trades - 1) % HISTORY_SIZE;
                    if (recent[index] == null) recent[index] = new HistoryLine();
                    var line = recent[index];
                    line.name = p.name;
                    line.day = day;
                    line.quantity = quantity;
                    line.label = label;
                    line.delta = delta;
                }
            }
        }
        var history = new ArrayList<String>(HISTORY_SIZE);
        for (int offset = 1; offset <= Math.min(trades, HISTORY_SIZE); offset++)
            history.add(recent[(trades - offset) % HISTORY_SIZE].format());
        if (day >= 0) curve.addLast(realized);
        long floating = 0;
        for (var p : positions.values()) floating += (long) p.shares * p.mark - p.basis;
        return new InvestmentRecord(
                realized,
                floating,
                fees,
                drawdown,
                trades,
                List.copyOf(curve),
                List.copyOf(history));
    }

    public String chart() {
        long min = curve.stream().mapToLong(Long::longValue).min().orElse(0);
        long max = curve.stream().mapToLong(Long::longValue).max().orElse(0);
        var line = new StringBuilder();
        for (long n : curve)
            line.append(
                    "▁▂▃▄▅▆▇█"
                            .charAt(
                                    max == min
                                            ? 3
                                            : (int) Math.round(7.0 * (n - min) / (max - min))));
        return line + "  最低 " + min + " · 最高 " + max;
    }
}
