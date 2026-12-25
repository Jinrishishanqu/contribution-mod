package cn.contribution.chronicle;

import static cn.contribution.account.AccountService.uuidBytes;

import cn.contribution.config.ServerConfig;
import cn.contribution.database.DatabaseService;
import cn.contribution.database.DatabaseState;
import cn.contribution.profile.ProfileService;

import java.sql.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;

public final class ChronicleService {
    public static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final int SIZE = 6;
    private final DatabaseService database;
    private final boolean main;
    private final AtomicBoolean working = new AtomicBoolean();

    public record Entry(
            long id,
            String category,
            long time,
            String title,
            String body,
            long landmark,
            String author,
            int revision,
            boolean hidden,
            List<String> guests) {
        public String date() {
            return Instant.ofEpochSecond(time).atZone(ZONE).toLocalDate().toString();
        }
    }

    public record Feed(String error, List<Entry> rows, boolean more) {}

    public record Result(String text, long id) {}

    public ChronicleService(DatabaseService database, ServerConfig config) {
        this.database = database;
        main = config.mainServer;
    }

    public static long time(Connection c) throws SQLException {
        try (var s = c.prepareStatement("SELECT CURRENT_TIMESTAMP(6)");
                var r = s.executeQuery()) {
            r.next();
            return r.getTimestamp(1, Calendar.getInstance(TimeZone.getTimeZone("UTC")))
                    .toInstant()
                    .getEpochSecond();
        }
    }

    public void tick() {
        if (!main
                || database.state() != DatabaseState.AVAILABLE
                || !working.compareAndSet(false, true)) return;
        scan().whenComplete(
                        (v, e) -> {
                            working.set(false);
                            if (e != null)
                                org.slf4j.LoggerFactory.getLogger(ChronicleService.class)
                                        .warn("Milestone check deferred", e);
                        });
    }

    public CompletableFuture<Void> scan() {
        return database.transaction(
                c -> {
                    long now = time(c);
                    try (var s =
                                    c.prepareStatement(
                                            "SELECT"
                                                + " COALESCE(SUM(total_placed),0),COALESCE(SUM(total_mined),0)"
                                                + " FROM player_activity_stats");
                            var rows = s.executeQuery()) {
                        rows.next();
                        milestone(c, now, "placed", "累计放置", rows.getLong(1), 10_000, " 块");
                        milestone(c, now, "mined", "累计挖掘", rows.getLong(2), 10_000, " 块");
                    }
                    try (var s =
                                    c.prepareStatement(
                                            "SELECT COUNT(*) FROM verified_task WHERE phase='DONE'"
                                                    + " AND publisher_uuid IS NOT NULL");
                            var rows = s.executeQuery()) {
                        rows.next();
                        milestone(c, now, "orders", "已完成玩家委托", rows.getLong(1), 10, " 份");
                    }
                    try (var s =
                                    c.prepareStatement(
                                            "SELECT total_income FROM contribution_account WHERE"
                                                + " LEFT(player_name_normalized,4)<>'bot_' ORDER BY"
                                                + " total_income DESC LIMIT 1");
                            var rows = s.executeQuery()) {
                        if (rows.next())
                            milestone(c, now, "income", "单人历史收入最高值", rows.getLong(1), 1000, " 点");
                    }
                    return null;
                });
    }

    private static void milestone(
            Connection c, long now, String key, String title, long value, long step, String unit)
            throws SQLException {
        if (value < step) return;
        while (step <= value / 10) step *= 10;
        if (value / step >= 5) step *= 5;
        else if (value / step >= 2) step *= 2;
        // Historical counters may predate the archive. Only claim the highest observed threshold.
        try (var q = c.prepareStatement("SELECT 1 FROM community_event WHERE event_key=?")) {
            q.setString(1, key + "-" + step);
            try (var r = q.executeQuery()) {
                if (r.next()) return;
            }
        }
        log(
                c,
                key + "-" + step,
                "milestone",
                now,
                title + "达到 " + step + unit,
                "采样时为 " + value + unit + "。日期为首次观测到该档位的日期，包含升级前的累计记录。");
    }

    public static void challenge(Connection c, long week, String title, long seconds)
            throws SQLException {
        log(
                c,
                "week-" + week,
                "challenge",
                seconds,
                "全服挑战达成",
                Instant.ofEpochSecond(week).atZone(ZONE).toLocalDate() + " 当周 · " + title);
    }

    private static void log(
            Connection c, String key, String category, long seconds, String title, String body)
            throws SQLException {
        try (var q =
                c.prepareStatement(
                        "INSERT INTO"
                            + " community_event(event_key,category,occurred_at,headline,narrative,author_name)"
                            + " VALUES(?,?,?,?,?,'系统') ON DUPLICATE KEY UPDATE"
                            + " event_key=VALUES(event_key)")) {
            q.setString(1, key);
            q.setString(2, category);
            q.setLong(3, seconds);
            q.setString(4, title);
            q.setString(5, body);
            q.executeUpdate();
        }
    }

    public CompletableFuture<Feed> feed(UUID viewer, String filter, int page, String owner) {
        return database.transaction(
                c -> {
                    if (!Set.of("all", "manual", "milestone", "challenge", "tickets", "hidden")
                                    .contains(filter)
                            || page < 1
                            || page > 100000) return new Feed("页码或分类无效", List.of(), false);
                    boolean tickets = filter.equals("tickets");
                    UUID whom = viewer;
                    if (tickets && owner != null) {
                        try (var q =
                                c.prepareStatement(
                                        "SELECT player_uuid FROM contribution_account WHERE"
                                                + " player_name_normalized=?")) {
                            q.setString(1, owner.toLowerCase(Locale.ROOT));
                            try (var r = q.executeQuery()) {
                                if (!r.next()) return new Feed("玩家不存在", List.of(), false);
                                whom =
                                        cn.contribution.account.AccountService.bytesUuid(
                                                r.getBytes(1));
                            }
                        }
                        if (!ProfileService.canSeeCollection(c, whom, viewer))
                            return new Feed("这位玩家未公开图鉴", List.of(), false);
                    }
                    String match =
                            tickets
                                    ? " AND EXISTS (SELECT 1 FROM community_ticket t WHERE"
                                            + " t.event_id=e.event_id AND t.player_uuid=?)"
                                    : filter.equals("all") || filter.equals("hidden")
                                            ? ""
                                            : filter.equals("manual")
                                                    ? " AND category IN ('manual','activity')"
                                                    : " AND category=?";
                    var data = new ArrayList<Entry>();
                    try (var q =
                            c.prepareStatement(
                                    "SELECT * FROM community_event e WHERE hidden=?"
                                            + match
                                            + " ORDER BY occurred_at DESC,event_id DESC LIMIT 7"
                                            + " OFFSET ?")) {
                        int n = 1;
                        q.setBoolean(n++, filter.equals("hidden"));
                        if (tickets) q.setBytes(n++, uuidBytes(whom));
                        else if (!match.isEmpty() && !filter.equals("manual"))
                            q.setString(n++, filter);
                        q.setInt(n, SIZE * (page - 1));
                        try (var r = q.executeQuery()) {
                            while (r.next()) data.add(read(r, List.of()));
                        }
                    }
                    boolean more = data.size() > SIZE;
                    if (more) data.removeLast();
                    return new Feed("", List.copyOf(data), more);
                });
    }

    private static Entry read(ResultSet r, List<String> guests) throws SQLException {
        return new Entry(
                r.getLong("event_id"),
                r.getString("category"),
                r.getLong("occurred_at"),
                r.getString("headline"),
                r.getString("narrative"),
                r.getLong("landmark_id"),
                r.getString("author_name"),
                r.getInt("revision"),
                r.getBoolean("hidden"),
                guests);
    }

    public CompletableFuture<Entry> get(long id, boolean admin) {
        return database.transaction(
                c -> {
                    var guests = new ArrayList<String>();
                    try (var q =
                            c.prepareStatement(
                                    "SELECT signature FROM community_ticket WHERE event_id=? ORDER"
                                            + " BY signature")) {
                        q.setLong(1, id);
                        try (var r = q.executeQuery()) {
                            while (r.next()) guests.add(r.getString(1));
                        }
                    }
                    try (var q =
                            c.prepareStatement("SELECT * FROM community_event WHERE event_id=?")) {
                        q.setLong(1, id);
                        try (var r = q.executeQuery()) {
                            return r.next() && (admin || !r.getBoolean("hidden"))
                                    ? read(r, List.copyOf(guests))
                                    : null;
                        }
                    }
                });
    }

    public CompletableFuture<Result> visibility(long id, int version, boolean hide) {
        return database.transaction(
                c -> {
                    try (var q =
                            c.prepareStatement(
                                    "UPDATE community_event SET hidden=?,revision=revision+1 WHERE"
                                            + " event_id=? AND revision=? AND hidden<>?")) {
                        q.setBoolean(1, hide);
                        q.setLong(2, id);
                        q.setInt(3, version);
                        q.setBoolean(4, hide);
                        return new Result(
                                q.executeUpdate() == 1
                                        ? (hide ? "已撤下该条目和对应的活动票" : "已恢复展示")
                                        : "记录已变化，请刷新",
                                id);
                    }
                });
    }

    private static boolean unsafe(String text) {
        return text.codePoints()
                .anyMatch(
                        c ->
                                Character.isISOControl(c)
                                        || Character.getType(c) == Character.FORMAT
                                        || c == '§');
    }

    private static CompletableFuture<Result> error(String message) {
        return CompletableFuture.completedFuture(new Result(message, 0));
    }

    public CompletableFuture<Result> save(
            String author, long id, int version, UUID nonce, String raw) {
        if (unsafe(raw) || raw.length() > 218) return error("内容过长或含控制字符");
        var fields = Arrays.stream(raw.split("\\|", -1)).map(String::strip).toArray(String[]::new);
        if (fields.length != 5) return error("需要日期、标题、参与者、设施和正文五项，正文请勿使用竖线");
        LocalDate day;
        long landmark;
        try {
            day = LocalDate.parse(fields[0]);
            landmark = Long.parseLong(fields[3]);
        } catch (DateTimeException | NumberFormatException bad) {
            return error("日期格式为 2026-01-31，设施填编号或 0");
        }
        String title = fields[1], body = fields[4];
        if (day.getYear() < 1970
                || landmark < 0
                || title.isEmpty()
                || title.length() > 30
                || body.isEmpty()
                || body.length() > 96) return error("请核对日期、设施、标题和正文长度");
        String[] names =
                fields[2].isBlank() || fields[2].equals("-")
                        ? new String[0]
                        : fields[2].split("[,，]", -1);
        if (names.length > 8 || fields[2].length() > 60) return error("最多 8 名参与者、总计 60 字符");
        return database.transaction(
                c -> {
                    long now = time(c);
                    if (day.isAfter(Instant.ofEpochSecond(now).atZone(ZONE).toLocalDate()))
                        return new Result("不能记录未来日期", 0);
                    var signers = new LinkedHashMap<UUID, String>();
                    for (var name : names) {
                        try (var q =
                                c.prepareStatement(
                                        "SELECT player_uuid,player_name FROM contribution_account"
                                                + " WHERE player_name_normalized=? FOR UPDATE")) {
                            q.setString(1, name.strip().toLowerCase(Locale.ROOT));
                            try (var r = q.executeQuery()) {
                                if (!r.next()) return new Result("未找到参与者 " + name, 0);
                                signers.put(
                                        cn.contribution.account.AccountService.bytesUuid(
                                                r.getBytes(1)),
                                        r.getString(2));
                            }
                        }
                    }
                    if (landmark > 0) {
                        try (var q =
                                c.prepareStatement(
                                        "SELECT landmark_id FROM landmark WHERE landmark_id=? AND"
                                                + " archived=0 FOR UPDATE")) {
                            q.setLong(1, landmark);
                            try (var r = q.executeQuery()) {
                                if (!r.next()) return new Result("设施不存在或已归档", 0);
                            }
                        }
                    }
                    long saved = id;
                    String key = "manual-" + nonce;
                    long when = day.atStartOfDay(ZONE).toEpochSecond();
                    if (id == 0) {
                        try (var q =
                                c.prepareStatement(
                                        "INSERT INTO"
                                            + " community_event(event_key,category,occurred_at,headline,narrative,landmark_id,author_name)"
                                            + " VALUES(?,'manual',?,?,?,?,?) ON DUPLICATE KEY"
                                            + " UPDATE event_key=VALUES(event_key)")) {
                            q.setString(1, key);
                            q.setLong(2, when);
                            q.setString(3, title);
                            q.setString(4, body);
                            q.setLong(5, landmark);
                            q.setString(6, author);
                            q.executeUpdate();
                        }
                        try (var q =
                                c.prepareStatement(
                                        "SELECT event_id,revision FROM community_event WHERE"
                                                + " event_key=? FOR UPDATE")) {
                            q.setString(1, key);
                            try (var r = q.executeQuery()) {
                                if (!r.next()) throw new SQLException("Missing event");
                                saved = r.getLong(1);
                                if (r.getInt(2) > 0) return new Result("该次发布已处理", saved);
                            }
                        }
                        try (var q =
                                c.prepareStatement(
                                        "UPDATE community_event SET revision=1 WHERE event_id=?")) {
                            q.setLong(1, saved);
                            q.executeUpdate();
                        }
                    } else {
                        try (var q =
                                c.prepareStatement(
                                        "UPDATE community_event SET"
                                            + " occurred_at=?,headline=?,narrative=?,landmark_id=?,author_name=?,revision=revision+1"
                                            + " WHERE event_id=? AND revision=? AND"
                                            + " category='manual'")) {
                            q.setLong(1, when);
                            q.setString(2, title);
                            q.setString(3, body);
                            q.setLong(4, landmark);
                            q.setString(5, author);
                            q.setLong(6, id);
                            q.setInt(7, version);
                            if (q.executeUpdate() != 1) return new Result("记录已变化，请刷新后重试", id);
                        }
                        try (var q =
                                c.prepareStatement(
                                        "DELETE FROM community_ticket WHERE event_id=?")) {
                            q.setLong(1, id);
                            q.executeUpdate();
                        }
                    }
                    try (var q =
                            c.prepareStatement(
                                    "INSERT INTO community_ticket(player_uuid,event_id,signature)"
                                            + " VALUES(?,?,?)")) {
                        for (var guest : signers.entrySet()) {
                            q.setBytes(1, uuidBytes(guest.getKey()));
                            q.setLong(2, saved);
                            q.setString(3, guest.getValue());
                            q.addBatch();
                        }
                        if (!signers.isEmpty()) q.executeBatch();
                    }
                    return new Result("已保存 · 参与者纪念票 " + signers.size() + " 张", saved);
                });
    }
}
