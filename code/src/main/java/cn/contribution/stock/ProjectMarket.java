package cn.contribution.stock;

import cn.contribution.telemetry.Telemetry;

import com.google.gson.Gson;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * All writes run inside the main market transaction under the market and hour locks. No world
 * access and no independent activity rewards or dividend budget.
 */
final class ProjectMarket {
    private ProjectMarket() {}

    private static final int DAY = 24, MAX_DAYS = 42, BASE = 32;
    private static final int MIN_WORK = 1000;
    private static final Map<String, CompanyLedger.Definition> SOURCES = sources();
    static final Map<String, Candidate> CATALOG = catalog();

    private static Map<String, CompanyLedger.Definition> sources() {
        Map<String, CompanyLedger.Definition> result = new HashMap<>();
        for (var def : CompanyLedger.DEFINITIONS) result.put(def.key(), def);
        return Map.copyOf(result);
    }

    record Candidate(String key, String name, String first, String second, String icon) {
        String business() {
            return SOURCES.get(first).name() + " × " + SOURCES.get(second).name();
        }

        String industry() {
            return "contribution:" + SOURCES.get(first).industry().path();
        }

        boolean ready(Map<String, CompanyLedger.Window> windows, long hour) {
            return windows.get(first).at(hour).week() >= MIN_WORK
                    && windows.get(second).at(hour).week() >= MIN_WORK;
        }

        Value value(Map<String, CompanyLedger.Window> windows, long hour) {
            var a = windows.get(first).at(hour);
            var b = windows.get(second).at(hour);
            return new Value(mean(a.day(), b.day()), mean(a.week(), b.week()));
        }
    }

    private static int mean(int a, int b) {
        return (int) Math.sqrt((long) a * b);
    }

    record Value(int day, int week) {
        int fair() {
            return CompanyPricing.value(BASE, day, week);
        }
    }

    private static Map<String, Candidate> catalog() {
        var result = new TreeMap<String, Candidate>();
        var pairs = new HashSet<String>();
        var names = new HashSet<String>();
        var icons = new HashSet<String>();
        for (var source : SOURCES.values()) {
            names.add(source.name());
            icons.add(source.icon());
        }
        try (var stream =
                ProjectMarket.class.getResourceAsStream("/contribution/project-companies.json")) {
            if (stream == null) throw new IOException("Missing project catalog");
            try (var reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
                for (var row : new Gson().fromJson(reader, Candidate[].class)) {
                    var pair =
                            row.first.compareTo(row.second) < 0
                                    ? row.first + ":" + row.second
                                    : row.second + ":" + row.first;
                    if (!row.key.matches("[a-z]{1,16}")
                            || result.put(row.key, row) != null
                            || row.name.isBlank()
                            || row.name.length() > 32
                            || !names.add(row.name)
                            || row.first.equals(row.second)
                            || !SOURCES.containsKey(row.first)
                            || !SOURCES.containsKey(row.second)
                            || !pairs.add(pair)
                            || !row.icon.matches("[a-z0-9_]+")
                            || !icons.add(row.icon))
                        throw new IOException("Invalid project " + row.key);
                }
            }
        } catch (IOException ex) {
            throw new ExceptionInInitializerError(ex);
        }
        return java.util.Collections.unmodifiableMap(result);
    }

    private record Issue(Candidate def, long notice, long id, long close, int supply) {
        long opens() {
            return notice + DAY;
        }

        long end() {
            return close > 0 ? close : opens() + MAX_DAYS * DAY;
        }

        String business() {
            return (close > 0 ? "@R:" : "@P:") + end() + ":" + def.business();
        }

        void observed(String phase, long hour) {
            if (Telemetry.enabled())
                Telemetry.committed(
                        "project_lifecycle",
                        null,
                        "project",
                        def.key,
                        "phase",
                        phase,
                        "epoch_hour",
                        hour,
                        "stock_id",
                        id,
                        "end_hour",
                        id == 0 ? opens() : end());
        }
    }

    private static List<Issue> live(Connection c) throws SQLException {
        var live = new ArrayList<Issue>();
        try (var q =
                        c.prepareStatement(
                                "SELECT"
                                    + " p.project_key,p.notice_hour,p.stock_id,p.close_hour,f.supply"
                                    + " FROM stock_project p LEFT JOIN stock_company f ON"
                                    + " f.stock_id=p.stock_id WHERE p.phase IN"
                                    + " ('ACTIVE','RETIRING','PREVIEW') ORDER BY p.notice_hour");
                var rows = q.executeQuery()) {
            while (rows.next()) {
                var def = CATALOG.get(rows.getString(1));
                if (def == null || (rows.getLong(3) > 0 && rows.getObject(5) == null))
                    throw new SQLException("Invalid active project");
                live.add(
                        new Issue(
                                def,
                                rows.getLong(2),
                                rows.getLong(3),
                                rows.getLong(4),
                                rows.getInt(5)));
            }
        }
        if (live.size() > 2) throw new SQLException("Project capacity exceeded");
        return live;
    }

    static void refresh(
            Connection c, long previous, long hour, Map<String, CompanyLedger.Window> windows)
            throws SQLException {
        var active = new HashSet<String>();
        for (var original : live(c)) {
            Issue issue = original;
            if (issue.id == 0) {
                if (hour < issue.opens()) {
                    active.add(issue.def.key);
                    continue;
                }
                issue = open(c, issue, issue.def.value(windows, issue.opens()));
            }
            // Only already-announced issues are replayed during downtime. At most 42 dates per
            // slot.
            if (issue.close == 0) {
                long first = Math.max((previous / DAY + 1) * DAY, issue.opens() + 11 * DAY);
                for (long d = first; d <= hour; d += DAY) {
                    if (d < issue.opens() + 39 * DAY && issue.def.ready(windows, d)) continue;
                    issue = new Issue(issue.def, issue.notice, issue.id, d + 72, issue.supply);
                    phase(c, issue, "RETIRING");
                    issue.observed("RETIRING", d);
                    break;
                }
            }
            long until = Math.min(hour, issue.end());
            update(c, issue, windows, Math.max(previous + 1, issue.opens()), until);
            if (issue.close > 0 && issue.close <= hour) {
                var value = issue.def.value(windows, issue.close);
                ProjectRedemption.clear(c, issue.id, issue.close, value.fair(), issue.supply);
                try (var q =
                        c.prepareStatement(
                                "UPDATE stock_listing SET status='DELISTED',delisted_day=? WHERE"
                                        + " stock_id=?")) {
                    q.setLong(1, issue.close / DAY);
                    q.setLong(2, issue.id);
                    q.executeUpdate();
                }
                phase(c, issue, "CLOSED");
                issue.observed("CLOSED", issue.close);
            } else active.add(issue.def.key);
        }
        // Do not backdate new announcements when the main server was offline.
        if (hour % DAY == 0 && active.size() < 2) nominate(c, hour, windows, active);
    }

    private static void nominate(
            Connection c,
            long hour,
            Map<String, CompanyLedger.Window> windows,
            java.util.Set<String> active)
            throws SQLException {
        var retired = new HashMap<String, Long>();
        try (var q =
                        c.prepareStatement(
                                "SELECT project_key, MAX(notice_hour), MAX(close_hour) FROM"
                                        + " stock_project GROUP BY project_key");
                var rows = q.executeQuery()) {
            while (rows.next()) {
                if (hour - rows.getLong(2) < 168) return;
                if (rows.getObject(3) != null) retired.put(rows.getString(1), rows.getLong(3));
            }
        }
        Candidate best = null;
        long oldest = Long.MAX_VALUE;
        int score = -1;
        // Catalog is in ASCII key order, the final tie breaker.
        for (var candidate : CATALOG.values()) {
            long closed = retired.getOrDefault(candidate.key, -1L);
            if (active.contains(candidate.key)
                    || closed >= 0 && hour - closed < 28 * DAY
                    || !candidate.ready(windows, hour)) continue;
            int week = candidate.value(windows, hour).week;
            if (closed < oldest || closed == oldest && week > score) {
                best = candidate;
                oldest = closed;
                score = week;
            }
        }
        if (best == null) return;
        try (var q =
                c.prepareStatement(
                        "INSERT INTO stock_project(notice_hour,project_key,phase)"
                                + " VALUES(?,?,'PREVIEW')")) {
            q.setLong(1, hour);
            q.setString(2, best.key);
            q.executeUpdate();
        }
        new Issue(best, hour, 0, 0, 0).observed("PREVIEW", hour);
    }

    private static Issue open(Connection c, Issue issue, Value value) throws SQLException {
        long id;
        try (var q =
                c.prepareStatement(
                        "INSERT INTO"
                            + " stock_listing(item_id,item_name,industry_id,listed_day,initial_price,price,high_price,low_price,wave_base,ou_noise,status,last_price_day)"
                            + " VALUES(?,?,?,?,?,?,?,?,0,0,'ACTIVE',?)",
                        PreparedStatement.RETURN_GENERATED_KEYS)) {
            q.setString(1, "minecraft:" + issue.def.icon);
            q.setString(2, issue.def.name);
            q.setString(3, issue.def.industry());
            q.setLong(4, issue.opens() / DAY);
            q.setInt(5, BASE);
            for (int i = 6; i <= 8; i++) q.setInt(i, value.fair());
            q.setLong(9, issue.opens() / DAY);
            q.executeUpdate();
            try (var keys = q.getGeneratedKeys()) {
                if (!keys.next()) throw new SQLException("Missing issue ID");
                id = keys.getLong(1);
            }
        }
        var opened = new Issue(issue.def, issue.notice, id, 0, 0);
        try (var q =
                c.prepareStatement(
                        "INSERT INTO stock_company(stock_id,company_key,fair,business)"
                                + " VALUES(?,?,?,?)")) {
            q.setLong(1, id);
            q.setString(2, "p-" + Long.toString(id, 36));
            q.setInt(3, value.fair());
            q.setString(4, opened.business());
            q.executeUpdate();
        }
        phase(c, opened, "ACTIVE");
        opened.observed("ACTIVE", opened.opens());
        return opened;
    }

    private static void phase(Connection c, Issue issue, String phase) throws SQLException {
        try (var q =
                c.prepareStatement(
                        "UPDATE stock_project SET stock_id=?,phase=?,close_hour=? WHERE"
                                + " notice_hour=?")) {
            q.setLong(1, issue.id);
            q.setString(2, phase);
            if (issue.close > 0) q.setLong(3, issue.close);
            else q.setNull(3, java.sql.Types.BIGINT);
            q.setLong(4, issue.notice);
            q.executeUpdate();
        }
    }

    private static void update(
            Connection c,
            Issue issue,
            Map<String, CompanyLedger.Window> windows,
            long from,
            long until)
            throws SQLException {
        int premium = CompanyPricing.premium(issue.supply);
        int high = 0, low = Integer.MAX_VALUE;
        Value last = issue.def.value(windows, until);
        int price = last.fair() + premium;
        // A delayed opening and expiry can be processed together. Do not make up the open.
        MarketTape.observe(
                c, issue.id, until, price, last.fair(), until == issue.opens() || until % DAY == 0);
        // At most two live projects. On the usual path, only one closed hour per project.
        try (var q =
                c.prepareStatement(
                        "INSERT INTO stock_daily_price(stock_id,game_day,price,status)"
                                + " VALUES(?,?,?,?) ON DUPLICATE KEY UPDATE"
                                + " price=VALUES(price),status=VALUES(status)")) {
            q.setLong(1, issue.id);
            for (long h = from; h <= until; h++) {
                int tick = issue.def.value(windows, h).fair() + premium;
                high = Math.max(high, tick);
                low = Math.min(low, tick);
                if (h == until || h % DAY == DAY - 1) {
                    q.setLong(2, h / DAY);
                    q.setInt(3, tick);
                    q.setString(4, status(issue, h));
                    q.addBatch();
                }
            }
            q.executeBatch();
        }
        try (var q =
                c.prepareStatement(
                        "UPDATE stock_company SET fair=?,points24=?,points168=?,business=? WHERE"
                                + " stock_id=?")) {
            q.setInt(1, last.fair());
            q.setInt(2, last.day);
            q.setInt(3, last.week);
            q.setString(4, issue.business());
            q.setLong(5, issue.id);
            q.executeUpdate();
        }
        try (var q =
                c.prepareStatement(
                        "UPDATE stock_listing SET"
                            + " price=?,high_price=GREATEST(high_price,?),low_price=LEAST(low_price,?),last_price_day=?,status=?,retirement_day=?"
                            + " WHERE stock_id=?")) {
            q.setInt(1, price);
            q.setInt(2, high);
            q.setInt(3, low);
            q.setLong(4, until / DAY);
            q.setString(5, issue.close > 0 ? "RETIRING" : "ACTIVE");
            if (issue.close > 0) q.setLong(6, issue.close / DAY);
            else q.setNull(6, java.sql.Types.BIGINT);
            q.setLong(7, issue.id);
            q.executeUpdate();
        }
        if (Telemetry.enabled())
            Telemetry.committed(
                    "project_hour",
                    null,
                    "project",
                    issue.def.key,
                    "stock_id",
                    issue.id,
                    "epoch_hour",
                    until,
                    "points_24h",
                    last.day,
                    "points_168h",
                    last.week,
                    "fair",
                    last.fair(),
                    "price",
                    price,
                    "supply",
                    issue.supply);
    }

    private static String status(Issue issue, long h) {
        if (issue.close == 0 || h < issue.close - 72) return "ACTIVE";
        return h < issue.close ? "RETIRING" : "DELISTED";
    }

    static List<StockView.News> news(Connection c, long untilClock) throws SQLException {
        List<StockView.News> result = new ArrayList<>();
        long hour = CompanyMarket.hour(c);
        for (var issue : live(c)) {
            String text = issue.def.name + " · " + issue.def.business();
            if (issue.id == 0) text = "上市预告 · " + text + " · " + (issue.opens() - hour) + " 小时后开盘";
            else if (issue.close > 0)
                text = "只可卖出 · " + issue.def.name + " · " + (issue.close - hour) + " 小时后按持股比例清算";
            else text = "在市项目 · " + text + " · 已上市 " + ((hour - issue.opens()) / DAY) + " 天";
            result.add(new StockView.News(text, untilClock, issue.close == 0));
        }
        try (var q =
                        c.prepareStatement(
                                "SELECT p.stock_id,s.item_name,p.close_hour,f.fair FROM"
                                        + " stock_project p JOIN stock_listing s ON"
                                        + " p.stock_id=s.stock_id JOIN stock_company f ON"
                                        + " f.stock_id=p.stock_id WHERE p.phase='CLOSED' ORDER BY"
                                        + " p.close_hour DESC,p.stock_id DESC LIMIT 2");
                var rows = q.executeQuery()) {
            while (rows.next()) {
                result.add(
                        new StockView.News(
                                "已清算 · #"
                                        + rows.getLong(1)
                                        + " "
                                        + rows.getString(2)
                                        + " · "
                                        + java.time.LocalDate.ofEpochDay(rows.getLong(3) / DAY)
                                        + " UTC · 基本价值 "
                                        + rows.getInt(4)
                                        + " 点",
                                untilClock,
                                false));
            }
        }
        return result;
    }
}
