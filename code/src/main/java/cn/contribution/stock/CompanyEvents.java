package cn.contribution.stock;

import cn.contribution.task.WeeklyChallenge;

import java.sql.*;
import java.time.*;
import java.util.*;

/** A public news projection, never an input to pricing. Visibility is checked on every read. */
public final class CompanyEvents {
    private CompanyEvents() {}

    public record Event(long seconds, long stock, String name, String source, String headline) {}

    private record Firm(long id, String name, String industry) {}

    static List<Event> range(Connection c, long stock, long first, long last) throws SQLException {
        var result = new ArrayList<Event>();
        var firms = new HashMap<String, Firm>();
        try (var q =
                c.prepareStatement(
                        "SELECT f.company_key,l.stock_id,l.item_name,l.industry_id FROM"
                            + " stock_company f JOIN stock_listing l ON f.stock_id=l.stock_id WHERE"
                            + " f.company_key NOT LIKE 'p-%' AND (?=0 OR f.stock_id=?)")) {
            q.setLong(1, stock);
            q.setLong(2, stock);
            try (var r = q.executeQuery()) {
                while (r.next())
                    firms.put(
                            r.getString(1), new Firm(r.getLong(2), r.getString(3), r.getString(4)));
            }
        }
        if (firms.isEmpty()) return List.of();
        long hour = CompanyMarket.hour(c);
        if (hour < 0) return List.of();
        long until = Math.min((last + 1) * 86400, (hour + 1) * 3600);
        // The original event may have been moderated. Missing older chronicles are allowed.
        try (var q =
                c.prepareStatement(
                        "SELECT w.closed_at,w.theme_key,w.week_start FROM verified_challenge_week w"
                            + " LEFT JOIN community_event e ON"
                            + " e.event_key=CONCAT('week-',w.week_start) WHERE w.succeeded=TRUE AND"
                            + " w.closed_at>=? AND w.closed_at<? AND (e.hidden=FALSE OR e.hidden IS"
                            + " NULL)")) {
            q.setLong(1, first * 86400);
            q.setLong(2, until);
            try (var r = q.executeQuery()) {
                while (r.next()) {
                    String theme = r.getString(2);
                    String key =
                            switch (theme) {
                                case "REDSTONE" -> "red";
                                case "HARVEST" -> "farm";
                                case "RAILWAY", "MARKET" -> "rail";
                                case "EXPEDITION" -> "camp";
                                case "FACTORY" -> "mill";
                                case "LIGHTS" -> "sky";
                                case "DEPTHS" -> "deep";
                                default -> "";
                            };
                    Firm f = firms.get(key);
                    if (f != null)
                        result.add(
                                new Event(
                                        r.getLong(1),
                                        f.id,
                                        f.name,
                                        "全服挑战 · " + StockAnalysis.date(r.getLong(3) / 86400),
                                        "达成「" + WeeklyChallenge.titleFor(theme) + "」"));
                }
            }
        }
        // A major facility requires public editorial coverage, never just a player's registration.
        try (var q =
                c.prepareStatement(
                        "SELECT l.completed_at,l.facility_type,l.name,l.landmark_id FROM landmark l"
                            + " WHERE l.archived=0 AND l.completed_at>=? AND l.completed_at<? AND"
                            + " EXISTS (SELECT 1 FROM community_event e WHERE"
                            + " e.landmark_id=l.landmark_id AND e.category='manual' AND"
                            + " e.hidden=FALSE) ORDER BY l.completed_at DESC,l.landmark_id LIMIT"
                            + " 500")) {
            q.setLong(1, first * 86400);
            q.setLong(2, until);
            try (var r = q.executeQuery()) {
                while (r.next()) {
                    String key =
                            switch (r.getString(2)) {
                                case "机器" -> "red";
                                case "农场" -> "farm";
                                case "交通", "仓储" -> "rail";
                                case "遗址" -> "book";
                                default -> "sky";
                            };
                    Firm f = firms.get(key);
                    if (f != null)
                        result.add(
                                new Event(
                                        r.getLong(1),
                                        f.id,
                                        f.name,
                                        "大事记 · 设施 #" + r.getLong(4),
                                        "「" + r.getString(3) + "」落成"));
                }
            }
        }
        // Count only fully closed UTC work days, once per new high. Equal records are not news.
        try (var q =
                c.prepareStatement(
                        "SELECT d.company_key,d.quote_day,d.units FROM market_work_day d WHERE"
                            + " d.quote_day BETWEEN ? AND ? AND d.units>0 AND NOT EXISTS (SELECT 1"
                            + " FROM market_work_day p WHERE p.company_key=d.company_key AND"
                            + " p.quote_day<d.quote_day AND p.units>=d.units)")) {
            q.setLong(1, first);
            q.setLong(2, Math.min(last, hour / 24 - 1));
            try (var r = q.executeQuery()) {
                while (r.next()) {
                    Firm f = firms.get(r.getString(1));
                    if (f != null)
                        result.add(
                                new Event(
                                        r.getLong(2) * 86400 + 86399,
                                        f.id,
                                        f.name,
                                        "行业建设 · 公司日结",
                                        "主营工作量创新高 " + points(r.getLong(3)) + " 分"));
                }
            }
        }
        annual(c, firms, result, first, Math.min(last, hour / 24 - 1));
        result.sort(
                Comparator.comparingLong(Event::seconds)
                        .reversed()
                        .thenComparingLong(Event::stock)
                        .thenComparing(Event::source)
                        .thenComparing(Event::headline));
        return List.copyOf(result);
    }

    private static String points(long units) {
        return String.format(Locale.ROOT, "%.2f", units / 20.0);
    }

    private static void annual(
            Connection c, Map<String, Firm> firms, List<Event> events, long first, long last)
            throws SQLException {
        int year = LocalDate.ofEpochDay(first).getYear();
        long end = LocalDate.of(year, 12, 31).toEpochDay();
        if (end > last) return;
        long start = LocalDate.of(year, 1, 1).toEpochDay();
        var totals = new HashMap<String, Long>();
        try (var q =
                c.prepareStatement(
                        "SELECT l.industry_id,SUM(w.units) FROM market_work_day w JOIN"
                            + " stock_company f ON f.company_key=w.company_key JOIN stock_listing l"
                            + " ON l.stock_id=f.stock_id WHERE w.quote_day BETWEEN ? AND ? AND"
                            + " EXISTS (SELECT 1 FROM market_report_clock WHERE since_hour<=?)"
                            + " GROUP BY l.industry_id")) {
            q.setLong(1, start);
            q.setLong(2, end);
            q.setLong(3, start * 24);
            try (var r = q.executeQuery()) {
                while (r.next()) totals.put(r.getString(1), r.getLong(2));
            }
        }
        long top = totals.values().stream().mapToLong(Long::longValue).max().orElse(0);
        if (top <= 0) return;
        for (var f : firms.values())
            if (totals.getOrDefault(f.industry, 0L) == top)
                events.add(
                        new Event(
                                end * 86400 + 86399,
                                f.id,
                                f.name,
                                "年度行业评选 · " + year,
                                "所属行业年度工作量第一 · " + points(top) + " 分"));
    }
}
