package cn.contribution.stock;

import static cn.contribution.account.AccountService.uuidBytes;

import cn.contribution.industry.BuiltInIndustry;

import java.sql.*;
import java.util.*;

/** Company-only holdings, including retired project issues. All money flows are post-fee. */
public record InvestmentReport(
        long invested,
        long returned,
        long value,
        long realized,
        long floating,
        long dividends,
        long fees,
        long pending,
        int mismatches,
        String best,
        long bestGain,
        String worst,
        long worstLoss,
        long peak,
        long peakDay,
        int skipped,
        List<Exposure> industries,
        int samples,
        Double portfolioReturn,
        Double benchmarkReturn,
        int trades,
        int page,
        int pages,
        List<Replay> replay) {
    public record Exposure(String name, long value) {}

    public record Replay(
            long hour,
            String company,
            String side,
            int quantity,
            long gross,
            long fee,
            long net,
            long gain) {}

    private static final int PAGE = 6;

    private static final class Holding {
        String name, industry;
        int mark, shares;
        long basis, realized, dividend, exitDeferred;

        long value() {
            return (long) mark * shares;
        }
    }

    private static final class Daily {
        final Map<Long, Integer> delta = new HashMap<>();
        long buys, sales;
    }

    public long profit() {
        return realized + floating + dividends;
    }

    static InvestmentReport load(Connection c, UUID owner, int requested) throws SQLException {
        var positions = new HashMap<Long, Holding>();
        var days = new TreeMap<Long, Daily>();
        var fills = new ArrayList<Replay>(PAGE);
        long invested = 0, returned = 0, fees = 0, loss = 0;
        String worst = "";
        int mismatches = 0;
        byte[] player = uuidBytes(owner);
        int trades;
        try (var q =
                c.prepareStatement(
                        "SELECT COUNT(*) FROM stock_trade t JOIN stock_company f"
                                + " ON f.stock_id=t.stock_id WHERE t.player_uuid=?")) {
            q.setBytes(1, player);
            try (var r = q.executeQuery()) {
                r.next();
                trades = r.getInt(1);
            }
        }
        int pages = Math.max(1, Math.ceilDiv(trades, PAGE)), page = Math.clamp(requested, 1, pages);
        int end = trades - (page - 1) * PAGE, ordinal = 0;
        try (var q =
                c.prepareStatement(
                        "SELECT"
                            + " t.stock_id,t.game_day,t.side,t.quantity,t.gross,t.fee,t.account_delta,l.item_name,l.industry_id,l.price,COALESCE(a.amount,b.amount,0)"
                            + " FROM stock_trade t JOIN stock_company f ON f.stock_id=t.stock_id"
                            + " JOIN stock_listing l ON l.stock_id=t.stock_id LEFT JOIN"
                            + " contribution_transaction a ON a.transaction_id=t.trade_id AND"
                            + " a.player_uuid=t.player_uuid AND a.source='contribution:stock' LEFT"
                            + " JOIN contribution_transaction_archive b ON"
                            + " b.transaction_id=t.trade_id AND b.player_uuid=t.player_uuid AND"
                            + " b.source='contribution:stock' WHERE t.player_uuid=? ORDER BY"
                            + " t.game_day,t.created_at,t.trade_id")) {
            q.setBytes(1, player);
            try (var r = q.executeQuery()) {
                while (r.next()) {
                    long id = r.getLong(1), hour = r.getLong(2);
                    String side = r.getString(3);
                    int count = r.getInt(4);
                    long gross = r.getLong(5),
                            fee = r.getLong(6),
                            net = r.getLong(7),
                            ledger = r.getLong(11);
                    var p = positions.computeIfAbsent(id, k -> new Holding());
                    p.name = r.getString(8);
                    p.industry = r.getString(9);
                    p.mark = r.getInt(10);
                    boolean buy = side.equals("BUY"), exit = side.equals("EXIT");
                    if (net != (buy ? -gross - fee : gross - fee)
                            || (!exit && ledger != net)
                            || (exit && (ledger < 0 || ledger > net))) mismatches++;
                    var day = days.computeIfAbsent(hour / 24, k -> new Daily());
                    day.delta.merge(id, buy ? count : -count, Integer::sum);
                    fees += fee;
                    long gain = 0;
                    if (buy) {
                        invested -= net;
                        day.buys -= net;
                        p.basis -= net;
                        p.shares += count;
                    } else {
                        if (count > p.shares || count < 1)
                            throw new SQLException("Missing investor cost basis");
                        long cost = p.basis * count / p.shares;
                        p.shares -= count;
                        p.basis -= cost;
                        returned += net;
                        day.sales += net;
                        gain = net - cost;
                        p.realized += gain;
                        if (exit) p.exitDeferred += net - ledger;
                        if (gain < loss) {
                            loss = gain;
                            worst = p.name + " · " + StockAnalysis.date(hour / 24);
                        }
                    }
                    if (ordinal >= end - PAGE && ordinal < end)
                        fills.add(new Replay(hour, p.name, side, count, gross, fee, net, gain));
                    ordinal++;
                }
            }
        }
        // Direct dividend entries live in either ledger. The same transaction may be mid-archive.
        long claimed = 0;
        var direct = new HashMap<String, Long>();
        try (var q =
                c.prepareStatement(
                        "SELECT reason,SUM(amount) FROM (SELECT transaction_id,reason,amount FROM"
                            + " contribution_transaction WHERE player_uuid=? AND"
                            + " source='contribution:stock' AND type IN ('STOCK','REFUND') UNION"
                            + " ALL SELECT b.transaction_id,b.reason,b.amount FROM"
                            + " contribution_transaction_archive b WHERE b.player_uuid=? AND"
                            + " b.source='contribution:stock' AND b.type IN ('STOCK','REFUND') AND"
                            + " NOT EXISTS(SELECT 1 FROM contribution_transaction a WHERE"
                            + " a.transaction_id=b.transaction_id)) cash WHERE reason LIKE '%周分红'"
                            + " OR reason='领取股票余款' GROUP BY reason")) {
            q.setBytes(1, player);
            q.setBytes(2, player);
            try (var r = q.executeQuery()) {
                while (r.next()) {
                    String reason = r.getString(1);
                    if (reason.equals("领取股票余款")) claimed += r.getLong(2);
                    else direct.put(reason.substring(0, reason.length() - 3), r.getLong(2));
                }
            }
        }
        long pending = 0;
        try (var q =
                c.prepareStatement(
                        "SELECT r.stock_id,r.amount,r.claimed,f.company_key FROM stock_refund r"
                                + " LEFT JOIN stock_company f ON f.stock_id=r.stock_id WHERE"
                                + " r.player_uuid=?")) {
            q.setBytes(1, player);
            try (var r = q.executeQuery()) {
                while (r.next()) {
                    claimed -= r.getLong(3);
                    String key = r.getString(4);
                    if (key == null) continue;
                    long amount = r.getLong(2);
                    pending += amount - r.getLong(3);
                    var p = positions.get(r.getLong(1));
                    if (p == null) {
                        mismatches++;
                        continue;
                    }
                    if (key.startsWith("p-")) p.exitDeferred -= amount;
                    else p.dividend += amount;
                }
            }
        }
        if (claimed != 0) mismatches++;
        var exposure = new TreeMap<String, Long>();
        long realized = 0, value = 0, basis = 0, dividends = 0, bestGain = 0;
        String best = "";
        for (var p : positions.values()) {
            var payment = direct.remove(p.name);
            if (payment != null) p.dividend += payment;
            if (p.exitDeferred != 0) mismatches++;
            value += p.value();
            basis += p.basis;
            realized += p.realized;
            dividends += p.dividend;
            if (p.value() > 0) exposure.merge(industry(p.industry), p.value(), Long::sum);
            long gain = p.realized + p.dividend + p.value() - p.basis;
            if (gain > bestGain || (gain == bestGain && gain > 0 && p.name.compareTo(best) < 0)) {
                best = p.name;
                bestGain = gain;
            }
        }
        mismatches += direct.size();
        var industries =
                exposure.entrySet().stream()
                        .map(e -> new Exposure(e.getKey(), e.getValue()))
                        .sorted(Comparator.comparingLong(Exposure::value).reversed())
                        .toList();
        var history = new Performance();
        if (!days.isEmpty()) history.calculate(c, player, days);
        return new InvestmentReport(
                invested,
                returned,
                value,
                realized,
                value - basis,
                dividends,
                fees,
                pending,
                mismatches,
                best,
                bestGain,
                worst,
                loss,
                history.peak,
                history.peakDay,
                history.skipped,
                industries,
                history.samples,
                history.percent(history.mine),
                history.percent(history.market),
                trades,
                page,
                pages,
                List.copyOf(fills.reversed()));
    }

    private static String industry(String id) {
        for (var i : BuiltInIndustry.values())
            if (id.equals("contribution:" + i.path())) return i.displayName();
        return id;
    }

    /**
     * Compare only adjacent, fully quoted dates. Contributions are put in at day start and
     * withdrawals at day end.
     */
    private static final class Performance {
        long peak, peakDay = -1, previousValue;
        double mine = 1, market = 1;
        int skipped, samples;
        final Map<Long, Integer> holdings = new HashMap<>();
        Map<Long, Integer> prior = Map.of();
        boolean valid;
        long previousDay = -1;

        Double percent(double multiple) {
            return samples == 0 || !Double.isFinite(multiple) ? null : (multiple - 1) * 100;
        }

        void calculate(Connection c, byte[] player, TreeMap<Long, Daily> trades)
                throws SQLException {
            long last = CompanyMarket.quoteDay(c);
            if (last < 0) return;
            try (var q =
                    c.prepareStatement(
                            "SELECT d.game_day,d.stock_id,d.price,f.company_key FROM"
                                + " stock_daily_price d JOIN stock_company f ON"
                                + " d.stock_id=f.stock_id WHERE d.game_day BETWEEN ? AND ? AND"
                                + " (f.company_key NOT LIKE 'p-%' OR EXISTS(SELECT 1 FROM"
                                + " stock_trade t WHERE t.stock_id=d.stock_id AND t.player_uuid=?))"
                                + " ORDER BY d.game_day,d.stock_id")) {
                q.setLong(1, trades.firstKey());
                q.setLong(2, last);
                q.setBytes(3, player);
                var open = trades.entrySet().iterator();
                Map.Entry<Long, Daily> next = open.hasNext() ? open.next() : null;
                try (var r = q.executeQuery()) {
                    boolean more = r.next();
                    while (more || next != null) {
                        long day =
                                Math.min(
                                        more ? r.getLong(1) : Long.MAX_VALUE,
                                        next == null ? Long.MAX_VALUE : next.getKey());
                        Map<Long, Integer> prices = new HashMap<>();
                        var regular = new HashSet<Long>();
                        while (more && r.getLong(1) == day) {
                            long id = r.getLong(2);
                            prices.put(id, r.getInt(3));
                            if (!r.getString(4).startsWith("p-")) regular.add(id);
                            more = r.next();
                        }
                        Daily flow = new Daily();
                        if (next != null && next.getKey() == day) {
                            flow = next.getValue();
                            next = open.hasNext() ? open.next() : null;
                        }
                        accept(day, prices, regular, flow);
                    }
                }
            }
        }

        void accept(long day, Map<Long, Integer> prices, Set<Long> regular, Daily flow) {
            if (previousDay >= 0 && day > previousDay + 1 && !holdings.isEmpty())
                skipped += Math.toIntExact(day - previousDay - 1);
            flow.delta.forEach((id, qty) -> holdings.merge(id, qty, Integer::sum));
            holdings.values().removeIf(count -> count == 0);
            boolean complete = prices.keySet().containsAll(holdings.keySet());
            long mark = 0;
            if (!complete) skipped++;
            else {
                for (var h : holdings.entrySet())
                    mark += (long) h.getValue() * prices.get(h.getKey());
                if (mark > peak) {
                    peak = mark;
                    peakDay = day;
                }
            }
            long capital = previousValue + flow.buys;
            if (complete
                    && valid
                    && day == previousDay + 1
                    && capital > 0
                    && regular.size() == CompanyLedger.DEFINITIONS.size()
                    && prior.keySet().containsAll(regular)) {
                double mean = 0;
                for (long id : regular) mean += (double) prices.get(id) / prior.get(id);
                mine *= (double) (mark + flow.sales) / capital;
                market *= mean / regular.size();
                samples++;
            }
            prior = prices;
            previousDay = day;
            previousValue = mark;
            valid = complete;
        }
    }
}
