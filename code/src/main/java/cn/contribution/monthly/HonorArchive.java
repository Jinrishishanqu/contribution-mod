package cn.contribution.monthly;

import static cn.contribution.account.AccountService.bytesUuid;
import static cn.contribution.monthly.MonthlyService.*;

import cn.contribution.chronicle.ChronicleService;

import java.math.BigInteger;
import java.sql.*;
import java.time.*;
import java.util.*;

/** A shared cursor and immutable keys make retries and multiple publishers safe. */
final class HonorArchive {
    static final List<String> KINDS =
            List.of("all", "manual", "milestone", "challenge", "activity", "facility", "tickets");
    private static final int LEDGER_LIMIT = 4096;

    private HonorArchive() {}

    private static void save(
            Connection c,
            String key,
            long time,
            String headline,
            String evidence,
            Long event,
            Long site)
            throws SQLException {
        try (var q =
                query(
                        c,
                        "INSERT INTO"
                            + " monthly_honor(honor_key,achieved_at,headline,evidence,event_id,landmark_id)"
                            + " VALUES(?,?,?,?,?,?) ON DUPLICATE KEY UPDATE"
                            + " honor_key=VALUES(honor_key)",
                        key,
                        time,
                        headline,
                        evidence,
                        event,
                        site)) {
            q.executeUpdate();
        }
    }

    static boolean nominate(Connection c, boolean site, long id) throws SQLException {
        String sql =
                site
                        ? "SELECT completed_at,name,builders FROM landmark WHERE landmark_id=? AND"
                                + " archived=1 FOR UPDATE"
                        : "SELECT occurred_at,headline,narrative FROM community_event WHERE"
                                + " event_id=? AND category='manual' AND hidden=FALSE FOR UPDATE";
        try (var q = query(c, sql, id);
                var r = q.executeQuery()) {
            if (!r.next()) return false;
            save(
                    c,
                    (site ? "site:" : "manual:") + id,
                    r.getLong(1),
                    (site ? "代表设施 · " : "特别荣誉 · ") + r.getString(2),
                    (site ? "管理员选录归档设施 · 建设者 " : "管理员选录手记 · ") + r.getString(3),
                    site ? null : id,
                    site ? id : null);
            return true;
        }
    }

    static void collect(Connection c, ZoneId zone) throws SQLException {
        int year, visitors;
        long lastIncome, lastEvent;
        LocalDate coverage;
        try (var q =
                        query(
                                c,
                                "SELECT coverage_start,next_year,last_income,last_event,visitors"
                                        + " FROM monthly_clock WHERE singleton_id=1 FOR UPDATE");
                var row = q.executeQuery()) {
            if (!row.next()) throw new SQLException("Missing monthly collector state");
            coverage = utc(row, 1).atZone(zone).toLocalDate();
            year = Math.max(row.getInt(2), coverage.getYear());
            lastIncome = row.getLong(3);
            lastEvent = row.getLong(4);
            visitors = row.getInt(5);
        }
        long now = ChronicleService.time(c);
        lastIncome = income(c, lastIncome, now - 60);
        var current = Instant.ofEpochSecond(now - 600).atZone(zone);
        if (year < current.getYear()) {
            annual(c, zone, year, coverage);
            year++;
        }
        try (var q =
                        query(
                                c,
                                "SELECT event_id,event_key,occurred_at,headline,category FROM"
                                    + " community_event WHERE event_id>? ORDER BY event_id LIMIT"
                                    + " 128",
                                lastEvent);
                var row = q.executeQuery()) {
            while (row.next()) {
                lastEvent = row.getLong(1);
                long when = row.getLong(3);
                switch (row.getString(5)) {
                    case "challenge" -> firstChallenge(c, lastEvent);
                    case "activity" -> {
                        int count =
                                Math.toIntExact(
                                        scalar(
                                                c,
                                                "SELECT COUNT(*) FROM community_ticket WHERE"
                                                        + " event_id=?",
                                                lastEvent));
                        if (count > 0 && count >= visitors) {
                            save(
                                    c,
                                    "activity:" + lastEvent,
                                    when,
                                    "到场纪录 · " + row.getString(4),
                                    count
                                            + " 人 · 按结算时实际到场的纪念票统计"
                                            + (count == visitors ? "，并列当时纪录" : ""),
                                    lastEvent,
                                    null);
                            visitors = count;
                        }
                    }
                    default -> {}
                }
            }
        }
        try (var q =
                query(
                        c,
                        "UPDATE monthly_clock SET next_year=?,last_income=?,last_event=?,visitors=?"
                                + " WHERE singleton_id=1",
                        year,
                        lastIncome,
                        lastEvent,
                        visitors)) {
            q.executeUpdate();
        }
    }

    private record Delta(UUID player, String name, long income, long time) {}

    private static long income(Connection c, long cursor, long until) throws SQLException {
        // Each branch walks a primary key range. The archive may contain the same record during a
        // move.
        var rows = new TreeMap<Long, Delta>();
        for (String table :
                List.of("contribution_transaction", "contribution_transaction_archive")) {
            try (var q =
                            query(
                                    c,
                                    "SELECT"
                                        + " record_no,player_uuid,player_name,income_delta,created_at"
                                        + " FROM "
                                            + table
                                            + " WHERE record_no>? ORDER BY record_no LIMIT ?",
                                    cursor,
                                    LEDGER_LIMIT);
                    var r = q.executeQuery()) {
                while (r.next())
                    rows.putIfAbsent(
                            r.getLong(1),
                            new Delta(
                                    bytesUuid(r.getBytes(2)),
                                    r.getString(3),
                                    r.getLong(4),
                                    utc(r, 5).getEpochSecond()));
            }
        }
        if (rows.isEmpty()) return cursor;
        var amounts = new HashMap<UUID, Long>();
        var awarded = new HashSet<Long>();
        int taken = 0;
        for (var entry : rows.entrySet()) {
            var delta = entry.getValue();
            if (taken++ >= LEDGER_LIMIT || delta.time > until) break;
            cursor = entry.getKey();
            if (delta.income == 0 || delta.name.toLowerCase(Locale.ROOT).startsWith("bot_"))
                continue;
            if (!amounts.containsKey(delta.player))
                amounts.put(
                        delta.player,
                        scalar(
                                c,
                                "SELECT running_income FROM monthly_income WHERE player_uuid=?",
                                delta.player));
            long previous = amounts.get(delta.player), next = previous + delta.income;
            amounts.put(delta.player, next);
            if (next < 1000 || delta.income <= 0) continue;
            for (long base = 1000; base <= Integer.MAX_VALUE; base *= 10) {
                if (base > next) break;
                for (int factor : new int[] {1, 2, 5}) {
                    long step = base * factor;
                    if (previous < step && next >= step && awarded.add(step))
                        save(
                                c,
                                "income:" + step,
                                delta.time,
                                delta.name + " · 首达 " + step + " 点",
                                "按留存流水的累计收入净增量 · 第 " + cursor + " 笔（同刻按流水号）",
                                null,
                                null);
                }
            }
        }
        if (!amounts.isEmpty())
            try (var q =
                    c.prepareStatement(
                            "INSERT INTO monthly_income(player_uuid,running_income) VALUES(?,?) ON"
                                + " DUPLICATE KEY UPDATE running_income=VALUES(running_income)")) {
                for (var a : amounts.entrySet()) {
                    q.setBytes(1, cn.contribution.account.AccountService.uuidBytes(a.getKey()));
                    q.setLong(2, a.getValue());
                    q.addBatch();
                }
                q.executeBatch();
            }
        return cursor;
    }

    private static void annual(Connection c, ZoneId zone, int year, LocalDate coverage)
            throws SQLException {
        var end = LocalDate.of(year + 1, 1, 1).atStartOfDay(zone).toEpochSecond();
        var winners = new HashMap<String, BigInteger>();
        try (var q =
                        query(
                                c,
                                "SELECT b.industry_id,b.player_uuid,a.player_name,SUM(b.points) AS"
                                    + " total_points FROM monthly_build b JOIN contribution_account"
                                    + " a ON a.player_uuid=b.player_uuid WHERE b.month_key BETWEEN"
                                    + " ? AND ? AND b.industry_id<>'' AND"
                                    + " LEFT(a.player_name_normalized,4)<>'bot_' GROUP BY"
                                    + " b.industry_id,b.player_uuid,a.player_name ORDER BY"
                                    + " b.industry_id,total_points DESC,a.player_name",
                                year * 100 + 1,
                                year * 100 + 12);
                var r = q.executeQuery()) {
            while (r.next()) {
                String industry = r.getString(1);
                BigInteger value = r.getBigDecimal(4).toBigInteger();
                if (value.signum() <= 0
                        || !winners.computeIfAbsent(industry, unused -> value).equals(value))
                    continue;
                String span = year == coverage.getYear() ? " · 自 " + coverage + " 起" : "";
                save(
                        c,
                        "year:" + year + ":" + industry + ":" + bytesUuid(r.getBytes(2)),
                        end - 1,
                        year + " " + industry(industry) + " · " + r.getString(3),
                        "年度建设度 " + value + " · 同分并列" + span,
                        null,
                        null);
            }
        }
    }

    private static void firstChallenge(Connection c, long id) throws SQLException {
        // Score rows identify everyone who helped. Medal eligibility is a stricter, separate rule.
        try (var q =
                        query(
                                c,
                                "SELECT w.week_start,e.event_id,e.occurred_at,e.narrative FROM"
                                        + " verified_challenge_week w JOIN community_event e ON"
                                        + " e.event_key=CONCAT('week-',w.week_start) WHERE"
                                        + " w.succeeded=TRUE ORDER BY w.week_start LIMIT 1");
                var r = q.executeQuery()) {
            if (!r.next() || r.getLong(2) != id) return;
            try (var people =
                            query(
                                    c,
                                    "SELECT s.player_uuid,a.player_name FROM"
                                        + " verified_challenge_score s JOIN contribution_account a"
                                        + " ON a.player_uuid=s.player_uuid WHERE week_start=? AND"
                                        + " (goal_a>0 OR goal_b>0 OR goal_c>0)",
                                    r.getLong(1));
                    var names = people.executeQuery()) {
                while (names.next())
                    save(
                            c,
                            "first:" + bytesUuid(names.getBytes(1)),
                            r.getLong(3),
                            "首届挑战达成 · " + names.getString(2),
                            r.getString(4) + " · 有有效进度的参与者",
                            id,
                            null);
            }
        }
    }

    static HistoryPage read(Connection c, UUID viewer, String period, String kind, int page)
            throws SQLException {
        if (page < 1 || page > 100000) return null;
        var stories = new ArrayList<Story>();
        if (kind.equals("hall")) {
            try (var q =
                            query(
                                    c,
                                    "SELECT"
                                        + " h.achieved_at,h.headline,h.evidence,h.event_id,h.landmark_id"
                                        + " FROM monthly_honor h LEFT JOIN community_event e ON"
                                        + " h.event_id=e.event_id LEFT JOIN landmark l ON"
                                        + " h.landmark_id=l.landmark_id WHERE (h.event_id IS NULL"
                                        + " OR e.hidden=FALSE) AND (h.landmark_id IS NULL OR"
                                        + " l.archived=1) ORDER BY h.achieved_at DESC,h.honor_key"
                                        + " LIMIT ? OFFSET ?",
                                    PAGE_SIZE + 1,
                                    (page - 1) * PAGE_SIZE);
                    var r = q.executeQuery()) {
                while (r.next())
                    stories.add(
                            new Story(
                                    r.getLong(1),
                                    r.getString(2),
                                    r.getString(3),
                                    r.getLong(4) != 0
                                            ? "chronicle view " + r.getLong(4)
                                            : r.getLong(5) != 0
                                                    ? "facility view " + r.getLong(5)
                                                    : ""));
            }
        } else {
            if (!KINDS.contains(kind)) return null;
            long start = 0, end = Long.MAX_VALUE;
            if (!period.equals("all")) {
                try {
                    var month = YearMonth.parse(period.length() == 4 ? period + "-01" : period);
                    if (month.getYear() < 1970 || month.getYear() > 9999) return null;
                    start = month.atDay(1).atStartOfDay(ChronicleService.ZONE).toEpochSecond();
                    end =
                            month.plusMonths(period.length() == 4 ? 12 : 1)
                                    .atDay(1)
                                    .atStartOfDay(ChronicleService.ZONE)
                                    .toEpochSecond();
                } catch (DateTimeException bad) {
                    return null;
                }
            }
            // Activities and challenges already write canonical community_event records.
            // A personal ticket is an annotation, never an extra public row.
            boolean all = kind.equals("all"), tickets = kind.equals("tickets");
            String records =
                    "SELECT e.occurred_at AS stamp,e.headline AS heading,e.category AS"
                        + " kind,e.event_id AS source_id, CASE WHEN mine.event_id IS NULL THEN 0"
                        + " ELSE 1 END AS owned FROM community_event e LEFT JOIN community_ticket"
                        + " mine ON mine.event_id=e.event_id AND mine.player_uuid=? WHERE"
                        + " e.hidden=FALSE AND e.occurred_at>=? AND e.occurred_at<?"
                            + (all
                                    ? ""
                                    : tickets
                                            ? " AND mine.event_id IS NOT NULL"
                                            : " AND e.category=?");
            String sites =
                    "SELECT completed_at AS stamp,name AS heading,'facility' AS kind,landmark_id AS"
                            + " source_id,0 AS owned FROM landmark WHERE archived<>2 AND"
                            + " completed_at>=? AND completed_at<?";
            var args = new ArrayList<Object>();
            String sql;
            if (kind.equals("facility")) {
                sql = sites;
                args.add(start);
                args.add(end);
            } else {
                sql = records;
                args.add(viewer);
                args.add(start);
                args.add(end);
                if (all) {
                    sql += " UNION ALL " + sites;
                    args.add(start);
                    args.add(end);
                } else if (!tickets) args.add(kind);
            }
            args.add(PAGE_SIZE + 1);
            args.add((page - 1) * PAGE_SIZE);
            try (var q =
                            query(
                                    c,
                                    sql
                                            + " ORDER BY stamp DESC,kind,source_id DESC LIMIT ?"
                                            + " OFFSET ?",
                                    args.toArray());
                    var r = q.executeQuery()) {
                while (r.next()) {
                    String tag = r.getString(3);
                    String type =
                            switch (tag) {
                                case "challenge" -> "挑战";
                                case "milestone" -> "里程碑";
                                case "activity" -> "活动";
                                case "facility" -> "设施落成";
                                default -> "手记";
                            };
                    stories.add(
                            new Story(
                                    r.getLong(1),
                                    r.getString(2),
                                    type + (r.getInt(5) == 1 ? " · 我的纪念票" : ""),
                                    (tag.equals("facility") ? "facility view " : "chronicle view ")
                                            + r.getLong(4)));
                }
            }
        }
        return new HistoryPage(
                stories.stream().limit(PAGE_SIZE).toList(), stories.size() > PAGE_SIZE);
    }
}
