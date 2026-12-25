package cn.contribution.monthly;

import static cn.contribution.account.AccountService.bytesUuid;
import static cn.contribution.account.AccountService.uuidBytes;

import cn.contribution.chronicle.ChronicleService;
import cn.contribution.config.ServerConfig;
import cn.contribution.database.DatabaseService;
import cn.contribution.database.DatabaseState;
import cn.contribution.industry.BuiltInIndustry;
import cn.contribution.shop.Cosmetic;
import cn.contribution.title.TitleCatalog;

import java.math.BigInteger;
import java.sql.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;

/** No cross-user caches. Every read authorizes the requested month against shared storage. */
public final class MonthlyService {
    static final int PAGE_SIZE = 6;
    static final List<String> COVERS = List.of("book", "forest", "copper");
    private final DatabaseService db;
    private final ZoneId zone;
    private final boolean main;
    private final AtomicBoolean busy = new AtomicBoolean();

    public MonthlyService(DatabaseService db, ServerConfig config) {
        this.db = db;
        zone = ZoneId.of(config.rewards.timeZone);
        main = config.mainServer;
    }

    public void tick() {
        if (!main || db.state() != DatabaseState.AVAILABLE || !busy.compareAndSet(false, true))
            return;
        scan().whenComplete(
                        (ignored, error) -> {
                            busy.set(false);
                            if (error != null)
                                org.slf4j.LoggerFactory.getLogger(MonthlyService.class)
                                        .warn("History processing postponed", error);
                        });
    }

    CompletableFuture<Void> scan() {
        return db.transaction(
                c -> {
                    HonorArchive.collect(c, zone);
                    return null;
                });
    }

    record Owner(UUID id, String name, YearMonth since) {}

    record Preference(boolean published, String cover) {}

    record Index(Owner owner, boolean self, List<YearMonth> months, boolean more) {}

    record Totals(BigInteger placed, BigInteger mined, String leading) {}

    record Examples(long count, List<String> names) {
        String display() {
            return count == 0
                    ? "0"
                    : count
                            + "  ·  "
                            + String.join("、", names)
                            + (count > names.size() ? " 等" : "");
        }
    }

    record Report(
            Owner owner,
            YearMonth month,
            boolean self,
            Preference preferences,
            ZoneId zone,
            LocalDate coverage,
            long online,
            long income,
            long positive,
            long jobs,
            Totals build,
            Examples sites,
            Examples events,
            Examples titles,
            Examples skins) {}

    static int key(YearMonth month) {
        return month.getYear() * 100 + month.getMonthValue();
    }

    static YearMonth month(int key) {
        return YearMonth.of(key / 100, key % 100);
    }

    private YearMonth now(Connection c) throws SQLException {
        return YearMonth.from(Instant.ofEpochSecond(ChronicleService.time(c)).atZone(zone));
    }

    static PreparedStatement query(Connection c, String sql, Object... params) throws SQLException {
        var q = c.prepareStatement(sql);
        try {
            int i = 0;
            for (Object arg : params) {
                if (arg instanceof UUID id) q.setBytes(++i, uuidBytes(id));
                else if (arg instanceof Instant moment)
                    q.setTimestamp(
                            ++i,
                            Timestamp.from(moment),
                            Calendar.getInstance(TimeZone.getTimeZone("UTC")));
                else q.setObject(++i, arg);
            }
            return q;
        } catch (SQLException e) {
            q.close();
            throw e;
        }
    }

    static Instant utc(ResultSet row, int index) throws SQLException {
        return row.getTimestamp(index, Calendar.getInstance(TimeZone.getTimeZone("UTC")))
                .toInstant();
    }

    private Owner owner(Connection c, UUID viewer, String player) throws SQLException {
        boolean own = player == null;
        try (var q =
                        query(
                                c,
                                "SELECT player_uuid,player_name,created_at FROM"
                                        + " contribution_account WHERE "
                                        + (own ? "player_uuid=?" : "player_name_normalized=?"),
                                own ? viewer : player.toLowerCase(Locale.ROOT));
                var r = q.executeQuery()) {
            if (!r.next()) return null;
            return new Owner(
                    bytesUuid(r.getBytes(1)),
                    r.getString(2),
                    YearMonth.from(utc(r, 3).atZone(zone)));
        }
    }

    CompletableFuture<Index> list(UUID viewer, String player, int page) {
        return db.transaction(
                c -> {
                    var target = owner(c, viewer, player);
                    if (target == null) return null;
                    boolean self = target.id.equals(viewer);
                    var current = now(c);
                    List<YearMonth> months = new ArrayList<>();
                    if (self) {
                        var start = current.minusMonths((long) (page - 1) * PAGE_SIZE);
                        for (int i = 0;
                                i <= PAGE_SIZE && !start.minusMonths(i).isBefore(target.since);
                                i++) months.add(start.minusMonths(i));
                    } else
                        try (var q =
                                        query(
                                                c,
                                                "SELECT month_key FROM monthly_preference WHERE"
                                                        + " player_uuid=? AND published=TRUE AND"
                                                        + " month_key BETWEEN ? AND ? ORDER BY"
                                                        + " month_key DESC LIMIT ? OFFSET ?",
                                                target.id,
                                                key(target.since),
                                                key(current),
                                                PAGE_SIZE + 1,
                                                (page - 1) * PAGE_SIZE);
                                var r = q.executeQuery()) {
                            while (r.next()) months.add(month(r.getInt(1)));
                        }
                    return new Index(
                            target,
                            self,
                            months.stream().limit(PAGE_SIZE).toList(),
                            months.size() > PAGE_SIZE);
                });
    }

    CompletableFuture<Report> view(UUID viewer, String player, YearMonth requested) {
        return db.transaction(
                c -> {
                    var target = owner(c, viewer, player);
                    var current = now(c);
                    var month = requested == null ? current : requested;
                    if (target == null || month.isBefore(target.since) || month.isAfter(current))
                        return null;
                    boolean self = target.id.equals(viewer);
                    var pref = new Preference(false, "book");
                    try (var q =
                                    query(
                                            c,
                                            "SELECT published,cover FROM monthly_preference WHERE"
                                                    + " player_uuid=? AND month_key=?",
                                            target.id,
                                            key(month));
                            var r = q.executeQuery()) {
                        if (r.next()) pref = new Preference(r.getBoolean(1), r.getString(2));
                    }
                    if (!self && !pref.published) return null;
                    return read(c, target, month, self, pref);
                });
    }

    // A cover change never publishes, and revocation is always allowed even if a configuration
    // changed.
    CompletableFuture<Boolean> preference(UUID viewer, YearMonth month, String option) {
        return db.transaction(
                c -> {
                    var owner = owner(c, viewer, null);
                    if (owner == null || month == null) return false;
                    if (option.equals("off")) {
                        try (var q =
                                query(
                                        c,
                                        "UPDATE monthly_preference SET published=FALSE WHERE"
                                                + " player_uuid=? AND month_key=?",
                                        viewer,
                                        key(month))) {
                            q.executeUpdate();
                            return true;
                        }
                    }
                    if (month.isBefore(owner.since) || month.isAfter(now(c))) return false;
                    boolean publish = option.equals("on");
                    if (!publish && !COVERS.contains(option)) return false;
                    String column = publish ? "published" : "cover";
                    try (var q =
                            query(
                                    c,
                                    "INSERT INTO monthly_preference(player_uuid,month_key,"
                                            + column
                                            + ") VALUES(?,?,?)"
                                            + " ON DUPLICATE KEY UPDATE "
                                            + column
                                            + "=VALUES("
                                            + column
                                            + ")",
                                    viewer,
                                    key(month),
                                    publish ? Boolean.TRUE : option)) {
                        q.executeUpdate();
                        return true;
                    }
                });
    }

    private Report read(Connection c, Owner owner, YearMonth month, boolean self, Preference pref)
            throws SQLException {
        var id = owner.id;
        LocalDate first = month.atDay(1), next = month.plusMonths(1).atDay(1);
        Instant start = first.atStartOfDay(zone).toInstant(),
                end = next.atStartOfDay(zone).toInstant();
        LocalDate coverage;
        try (var q = query(c, "SELECT coverage_start FROM monthly_clock WHERE singleton_id=1");
                var r = q.executeQuery()) {
            r.next();
            coverage = utc(r, 1).atZone(zone).toLocalDate();
        }
        long online =
                scalar(
                        c,
                        "SELECT SUM(online_seconds) FROM checkin_daily WHERE player_uuid=? AND"
                                + " calendar_day>=? AND calendar_day<?",
                        id,
                        db.rewardDates().store(first),
                        db.rewardDates().store(next));
        long jobs =
                scalar(
                        c,
                        "SELECT COUNT(*) FROM verified_task WHERE worker_uuid=? AND completed_at>=?"
                                + " AND completed_at<? AND phase='DONE'",
                        id,
                        start,
                        end);
        long income = 0, positive = 0;
        // The live and archived copies of one transaction may overlap during an import.
        String select = "SELECT transaction_id,amount,income_delta FROM ";
        String where = " WHERE player_uuid=? AND created_at>=? AND created_at<?";
        try (var q =
                        query(
                                c,
                                "SELECT SUM(income_delta),SUM(CASE WHEN amount>0 THEN amount ELSE 0"
                                        + " END) FROM ("
                                        + select
                                        + "contribution_transaction"
                                        + where
                                        + " UNION "
                                        + select
                                        + "contribution_transaction_archive"
                                        + where
                                        + ") tx",
                                id,
                                start,
                                end,
                                id,
                                start,
                                end);
                var r = q.executeQuery()) {
            r.next();
            income = r.getLong(1);
            positive = r.getLong(2);
        }
        var sites = new Samples();
        try (var q =
                        query(
                                c,
                                "SELECT name,builders FROM landmark WHERE archived<>2 AND"
                                    + " completed_at>=? AND completed_at<? ORDER BY completed_at"
                                    + " DESC,landmark_id",
                                start.getEpochSecond(),
                                end.getEpochSecond());
                var r = q.executeQuery()) {
            while (r.next())
                for (String builder : r.getString(2).split(",")) {
                    if (owner.name.equalsIgnoreCase(builder.strip())) {
                        sites.include(r.getString(1));
                        break;
                    }
                }
        }
        var events = new Samples();
        try (var q =
                        query(
                                c,
                                "SELECT e.title FROM server_event_guest g JOIN server_event e ON"
                                    + " g.event_id=e.event_id LEFT JOIN community_event h ON"
                                    + " h.event_key=CONCAT('activity:',e.event_id) WHERE"
                                    + " g.player_uuid=? AND g.checked_at>=? AND g.checked_at<? AND"
                                    + " e.cancelled=FALSE AND (h.hidden=FALSE OR h.event_id IS"
                                    + " NULL) ORDER BY g.checked_at DESC,e.event_id",
                                id,
                                start.getEpochSecond(),
                                end.getEpochSecond());
                var r = q.executeQuery()) {
            while (r.next()) events.include(r.getString(1));
        }
        var skins = new Samples();
        var titles = new Samples();
        try (var q =
                        query(
                                c,
                                "SELECT title_key FROM player_title_grant WHERE player_uuid=? AND"
                                        + " granted_at>=? AND granted_at<? ORDER BY granted_at"
                                        + " DESC,title_key",
                                id,
                                start,
                                end);
                var r = q.executeQuery()) {
            while (r.next()) {
                var key = r.getString(1);
                var title = TitleCatalog.entries().get(key);
                titles.include(title == null ? key : title.name());
            }
        }
        try (var q =
                        query(
                                c,
                                "SELECT cosmetic_key FROM player_cosmetic WHERE player_uuid=? AND"
                                        + " unlocked_at>=? AND unlocked_at<? ORDER BY unlocked_at"
                                        + " DESC,cosmetic_key",
                                id,
                                start,
                                end);
                var r = q.executeQuery()) {
            while (r.next()) {
                String key = r.getString(1);
                var item = Cosmetic.catalog().get(key);
                if (key.startsWith("skin/")) skins.include(item == null ? key : item.name());
                if (item != null && item.category().equals("称号")) titles.include(item.name());
            }
        }
        return new Report(
                owner,
                month,
                self,
                pref,
                zone,
                coverage,
                online,
                income,
                positive,
                jobs,
                totals(c, id, month),
                sites.finish(),
                events.finish(),
                titles.finish(),
                skins.finish());
    }

    private static final class Samples {
        long count;
        final List<String> names = new ArrayList<>();

        void include(String name) {
            count++;
            if (names.size() < 3) names.add(name);
        }

        Examples finish() {
            return new Examples(count, List.copyOf(names));
        }
    }

    static long scalar(Connection c, String sql, Object... params) throws SQLException {
        try (var q = query(c, sql, params);
                var r = q.executeQuery()) {
            return r.next() ? r.getLong(1) : 0;
        }
    }

    private static Totals totals(Connection c, UUID player, YearMonth month) throws SQLException {
        BigInteger mined = BigInteger.ZERO, placed = BigInteger.ZERO, high = BigInteger.ZERO;
        var leaders = new ArrayList<String>();
        try (var q =
                        query(
                                c,
                                "SELECT industry_id,placed,mined,points FROM monthly_build WHERE"
                                        + " player_uuid=? AND month_key=? ORDER BY industry_id",
                                player,
                                key(month));
                var r = q.executeQuery()) {
            while (r.next()) {
                String path = r.getString(1);
                if (path.isEmpty()) {
                    placed = r.getBigDecimal(2).toBigInteger();
                    mined = r.getBigDecimal(3).toBigInteger();
                    continue;
                }
                var points = r.getBigDecimal(4).toBigInteger();
                if (points.signum() <= 0 || points.compareTo(high) < 0) continue;
                if (points.compareTo(high) > 0) {
                    high = points;
                    leaders.clear();
                }
                leaders.add(industry(path));
            }
        }
        return new Totals(
                placed,
                mined,
                leaders.isEmpty() ? "暂无记录" : String.join("、", leaders) + " · " + high);
    }

    static String industry(String path) {
        for (var value : BuiltInIndustry.values())
            if (value.path().equals(path)) return value.displayName();
        return path;
    }

    public CompletableFuture<HistoryPage> history(
            UUID viewer, String period, String kind, int page) {
        return db.transaction(c -> HonorArchive.read(c, viewer, period, kind, page));
    }

    public record Story(long time, String headline, String basis, String command) {}

    public record HistoryPage(List<Story> stories, boolean more) {}

    public CompletableFuture<Boolean> nominate(boolean landmark, long id) {
        return db.transaction(c -> HonorArchive.nominate(c, landmark, id));
    }
}
