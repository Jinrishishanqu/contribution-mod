package cn.contribution.weekly;

import cn.contribution.chronicle.ChronicleService;
import cn.contribution.config.ServerConfig;
import cn.contribution.database.DatabaseService;
import cn.contribution.database.DatabaseState;
import cn.contribution.mail.PostOffice;
import cn.contribution.task.WeeklyChallenge;

import net.minecraft.server.MinecraftServer;

import java.sql.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;

/** Monday UTC editions. Only the main node publishes, using the shared database clock. */
public final class WeeklyService {
    static final long WEEK = 604800;
    static final int GRACE = 300;
    static final int PAGE_SIZE = 6;
    static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final DateTimeFormatter DATE =
            DateTimeFormatter.ofPattern("uuuu.MM.dd").withZone(ZONE);
    private final DatabaseService db;
    private final boolean main;
    private final AtomicBoolean busy = new AtomicBoolean();
    // Public numerical facts only. Titles and destinations never enter this cache.
    private volatile Digest cached;

    public WeeklyService(DatabaseService db, ServerConfig config) {
        this.db = db;
        main = config.mainServer;
    }

    static long start(long now) {
        return now - Math.floorMod(now - 4 * 86400, WEEK);
    }

    static String date(long seconds) {
        return DATE.format(Instant.ofEpochSecond(seconds));
    }

    record Jobs(long posts, long count, long amount) {}

    record Challenge(String title, String phase, int people, int medals) {}

    record Market(long from, long until, long leader, String name, long points, long paid) {}

    record Digest(long week, long asOf, Jobs jobs, Challenge challenge, Market market) {}

    record Story(String category, long time, String title, String command) {}

    record Edition(Digest digest, boolean preview, List<Story> stories) {}

    record Archive(List<Long> starts, boolean more) {}

    public void tick(MinecraftServer server) {
        if (!main || db.state() != DatabaseState.AVAILABLE || !busy.compareAndSet(false, true))
            return;
        db.transaction(c -> publish(c, ChronicleService.time(c)))
                .whenComplete(
                        (v, failure) -> {
                            busy.set(false);
                            if (failure != null)
                                org.slf4j.LoggerFactory.getLogger(WeeklyService.class)
                                        .warn("Weekly publication deferred", failure);
                        });
    }

    /**
     * One overdue issue per scheduler pass. Cursor, aggregate snapshot and one broadcast commit
     * together.
     */
    static boolean publish(Connection c, long now) throws SQLException {
        long week;
        try (var q =
                        c.prepareStatement(
                                "SELECT next_week FROM weekly_clock WHERE singleton_id=1 FOR"
                                        + " UPDATE");
                var r = q.executeQuery()) {
            if (!r.next()) throw new SQLException("Missing publication cursor");
            week = r.getLong(1);
        }
        if (week == 0) {
            cursor(c, start(now));
            return false;
        }
        long end = week + WEEK;
        if (now < end + GRACE) return false;
        Digest digest = collect(c, week, now);
        // Let the challenge and market settlement jobs finish. After six hours issue with explicit
        // gaps.
        if (now < end + 6 * 3600
                && (digest.challenge.phase.equals("open")
                        || (digest.market.from >= 0 && digest.market.until < end / 3600)))
            return false;
        write(c, digest);
        PostOffice.send(
                c,
                null,
                "weekly:" + week,
                "weekly",
                "服务器周报 · " + date(week),
                "本期回顾 "
                        + date(week)
                        + " 08:00 至 "
                        + date(end)
                        + " 08:00 的服务器动态。任务奖励到账 "
                        + digest.jobs.count
                        + " 笔，共 "
                        + digest.jobs.amount
                        + " 点。点开周报查看挑战、设施、市场与活动。",
                "weekly view " + week);
        cursor(c, end);
        return true;
    }

    private static void cursor(Connection c, long next) throws SQLException {
        try (var q =
                c.prepareStatement("UPDATE weekly_clock SET next_week=? WHERE singleton_id=1")) {
            q.setLong(1, next);
            q.executeUpdate();
        }
    }

    private static void write(Connection c, Digest d) throws SQLException {
        try (var q =
                c.prepareStatement(
                        "INSERT INTO"
                            + " weekly_issue(week_start,published_at,commissions,paid_jobs,paid_points,challenge_title,challenge_phase,participants,medals,first_hour,last_hour,lead_id,lead_name,lead_points,dividends)"
                            + " VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)")) {
            q.setLong(1, d.week);
            q.setLong(2, d.asOf);
            q.setLong(3, d.jobs.posts);
            q.setLong(4, d.jobs.count);
            q.setLong(5, d.jobs.amount);
            q.setString(6, d.challenge.title);
            q.setString(7, d.challenge.phase);
            q.setInt(8, d.challenge.people);
            q.setInt(9, d.challenge.medals);
            q.setLong(10, d.market.from);
            q.setLong(11, d.market.until);
            q.setLong(12, d.market.leader);
            q.setString(13, d.market.name);
            q.setLong(14, d.market.points);
            q.setLong(15, d.market.paid);
            q.executeUpdate();
        }
    }

    private static Digest read(Connection c, long key) throws SQLException {
        try (var q =
                c.prepareStatement(
                        "SELECT * FROM weekly_issue "
                                + (key == 0
                                        ? "ORDER BY week_start DESC LIMIT 1"
                                        : "WHERE week_start=?"))) {
            if (key != 0) q.setLong(1, key);
            try (var r = q.executeQuery()) {
                if (!r.next()) return null;
                var jobs =
                        new Jobs(
                                r.getLong("commissions"),
                                r.getLong("paid_jobs"),
                                r.getLong("paid_points"));
                var challenge =
                        new Challenge(
                                r.getString("challenge_title"),
                                r.getString("challenge_phase"),
                                r.getInt("participants"),
                                r.getInt("medals"));
                var market =
                        new Market(
                                r.getLong("first_hour"),
                                r.getLong("last_hour"),
                                r.getLong("lead_id"),
                                r.getString("lead_name"),
                                r.getLong("lead_points"),
                                r.getLong("dividends"));
                return new Digest(
                        r.getLong("week_start"),
                        r.getLong("published_at"),
                        jobs,
                        challenge,
                        market);
            }
        }
    }

    CompletableFuture<Archive> archive(int page) {
        return db.transaction(
                c -> {
                    var entries = new ArrayList<Long>();
                    try (var q =
                            c.prepareStatement(
                                    "SELECT week_start FROM weekly_issue ORDER BY week_start DESC"
                                            + " LIMIT 7 OFFSET ?")) {
                        q.setLong(1, (page - 1L) * PAGE_SIZE);
                        try (var r = q.executeQuery()) {
                            while (r.next()) entries.add(r.getLong(1));
                        }
                    }
                    boolean more = entries.size() > PAGE_SIZE;
                    if (more) entries.removeLast();
                    return new Archive(List.copyOf(entries), more);
                });
    }

    /** Zero opens the latest, -1 opens the current preview and positive keys select an archive. */
    CompletableFuture<Edition> edition(long key) {
        return db.transaction(
                c -> {
                    Digest digest = key < 0 ? null : read(c, key);
                    boolean preview = digest == null;
                    if (preview && key > 0) return null;
                    long now = ChronicleService.time(c);
                    if (preview) {
                        long week = start(now);
                        digest = cached;
                        if (digest == null
                                || digest.week != week
                                || digest.asOf > now
                                || now - digest.asOf >= 60) {
                            digest = collect(c, week, now);
                            cached = digest;
                        }
                    }
                    var stories =
                            WeeklyStories.links(c, digest.week, preview ? now : digest.week + WEEK);
                    return new Edition(digest, preview, stories);
                });
    }

    static Digest collect(Connection c, long week, long now) throws SQLException {
        long until = Math.min(week + WEEK, now);
        return new Digest(
                week, now, jobs(c, week, until), challenge(c, week), market(c, week, until));
    }

    // TASK_REWARD records a paid task. verified_task has no completion timestamp and unpaid tasks
    // may carry over.
    private static Jobs jobs(Connection c, long start, long end) throws SQLException {
        String total =
                "SELECT SUM(CASE WHEN type='TASK_POST' THEN 1 ELSE 0 END), SUM(CASE WHEN"
                        + " type='TASK_REWARD' THEN 1 ELSE 0 END), SUM(CASE WHEN type='TASK_REWARD'"
                        + " THEN amount ELSE 0 END) FROM ";
        String range = " WHERE source='contribution:task' AND created_at>=? AND created_at<?";
        try (var q =
                c.prepareStatement(
                        total
                                + "contribution_transaction"
                                + range
                                + " UNION ALL "
                                + total
                                + "contribution_transaction_archive"
                                + range)) {
            var utc = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
            for (int i = 1; i <= 3; i += 2) {
                q.setTimestamp(i, Timestamp.from(Instant.ofEpochSecond(start)), utc);
                q.setTimestamp(i + 1, Timestamp.from(Instant.ofEpochSecond(end)), utc);
            }
            long posts = 0, count = 0, amount = 0;
            try (var r = q.executeQuery()) {
                while (r.next()) {
                    posts += r.getLong(1);
                    count += r.getLong(2);
                    amount += r.getLong(3);
                }
            }
            return new Jobs(posts, count, amount);
        }
    }

    private static Challenge challenge(Connection c, long week) throws SQLException {
        try (var q =
                c.prepareStatement(
                        "SELECT theme_key,closed_at,succeeded,participants,medal_count FROM"
                                + " verified_challenge_week WHERE week_start=?")) {
            q.setLong(1, week);
            try (var r = q.executeQuery()) {
                if (!r.next()) return new Challenge("", "none", 0, 0);
                String title = WeeklyChallenge.titleFor(r.getString(1));
                if (r.getObject(2) != null)
                    return new Challenge(
                            title, r.getBoolean(3) ? "won" : "lost", r.getInt(4), r.getInt(5));
                try (var count =
                        c.prepareStatement(
                                "SELECT COUNT(*) FROM verified_challenge_score WHERE"
                                        + " week_start=?")) {
                    count.setLong(1, week);
                    try (var n = count.executeQuery()) {
                        n.next();
                        return new Challenge(title, "open", n.getInt(1), 0);
                    }
                }
            }
        }
    }

    private static Market market(Connection c, long week, long end) throws SQLException {
        long from = -1, until = -1;
        try (var q =
                        c.prepareStatement(
                                "SELECT r.since_hour,h.epoch_hour FROM market_report_clock r JOIN"
                                        + " company_clock h ON h.singleton_id=r.singleton_id WHERE"
                                        + " r.singleton_id=1");
                var r = q.executeQuery()) {
            if (r.next()) {
                from = Math.max(week / 3600, r.getLong(1));
                until = Math.min(end / 3600, r.getLong(2));
            }
        }
        if (from < 0 || from >= until) return new Market(from, until, 0, "", 0, 0);
        long id = 0, points = 0, paid = 0;
        String name = "";
        try (var q =
                c.prepareStatement(
                        "SELECT f.stock_id,s.item_name,SUM(w.units) AS total_units FROM"
                            + " market_work_day w JOIN stock_company f ON"
                            + " f.company_key=w.company_key JOIN stock_listing s ON"
                            + " s.stock_id=f.stock_id WHERE w.quote_day>=? AND w.quote_day<? AND"
                            + " f.company_key NOT LIKE 'p-%' GROUP BY f.stock_id,s.item_name ORDER"
                            + " BY total_units DESC,f.stock_id LIMIT 1")) {
            q.setLong(1, from / 24);
            q.setLong(2, (until + 23) / 24);
            try (var r = q.executeQuery()) {
                if (r.next() && r.getLong(3) >= 20) {
                    id = r.getLong(1);
                    name = r.getString(2);
                    points = r.getLong(3) / 20;
                }
            }
        }
        if (until == (week + WEEK) / 3600) {
            try (var q =
                    c.prepareStatement(
                            "SELECT COALESCE(SUM(distributed),0) FROM market_payout WHERE"
                                    + " week_end=?")) {
                q.setLong(1, until);
                try (var r = q.executeQuery()) {
                    r.next();
                    paid = r.getLong(1);
                }
            }
        }
        return new Market(from, until, id, name, points, paid);
    }
}
