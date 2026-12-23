package cn.contribution.stock;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.stream.Collectors;

/** Immutable quote displayed before a UI trade. All values remain untrusted at submission. */
public record StockTicket(boolean buy, int quantity, long day, List<Line> lines, long tag) {
    /**
     * For a company, price is the gross amount for the whole line and day is its UTC hour. Legacy
     * listings use unit price and game day.
     */
    public record Line(long id, int price) {}

    public StockTicket {
        lines = List.copyOf(lines);
        if (quantity < 1
                || quantity > StockTrading.MAX_SHARES
                || day < 2
                || tag < 0
                || lines.isEmpty()
                || lines.size() > 20) throw new IllegalArgumentException("无效的委托参数");
        var ids = new HashSet<Long>();
        for (var line : lines)
            if (line.id() <= 0 || line.price() <= 0 || !ids.add(line.id()))
                throw new IllegalArgumentException("股票编号或价格无效");
    }

    /** The last field identifies a local confirmation screen. Vanilla dialogs omit it. */
    public static StockTicket parse(String input) {
        if (input.length() > 768) throw new IllegalArgumentException();
        var fields = input.split(" ", -1);
        if (fields.length != 5 && fields.length != 6) throw new IllegalArgumentException();
        boolean buy =
                switch (fields[0]) {
                    case "buy" -> true;
                    case "sell" -> false;
                    default -> throw new IllegalArgumentException();
                };
        var ids = fields[1].split(",", -1);
        var prices = fields[3].split(",", -1);
        if (ids.length != prices.length || ids.length > 20) throw new IllegalArgumentException();
        var entries = new ArrayList<Line>();
        for (int i = 0; i < ids.length; i++)
            entries.add(new Line(Long.parseLong(ids[i]), Integer.parseInt(prices[i])));
        return new StockTicket(
                buy,
                Integer.parseInt(fields[2]),
                Long.parseLong(fields[4]),
                entries,
                fields.length == 6 ? Long.parseLong(fields[5]) : 0);
    }

    public String command() {
        var ids = lines.stream().map(l -> Long.toString(l.id())).collect(Collectors.joining(","));
        var prices =
                lines.stream()
                        .map(l -> Integer.toString(l.price()))
                        .collect(Collectors.joining(","));
        return "stock order "
                + (buy ? "buy " : "sell ")
                + ids
                + " "
                + quantity
                + " "
                + prices
                + " "
                + day
                + (tag == 0 ? "" : " " + tag);
    }
}
