package cn.contribution.hub;

import static cn.contribution.account.AccountService.*;

import cn.contribution.account.AccountIdentityService;
import cn.contribution.chronicle.ChronicleService;
import cn.contribution.database.DatabaseService;
import cn.contribution.task.TaskGoal;

import java.sql.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

public final class HubService {
    static final int LIMIT = 16;
    private final DatabaseService db;
    final EconomyReport economy;
    private final Map<UUID, Snapshot> recent = new HashMap<>();

    public HubService(DatabaseService database) {
        db = database;
        economy = new EconomyReport(db);
    }

    private record Snapshot(long at, CompletableFuture<Focus> data) {}

    public record Link(String name, String command) {}

    public record Focus(List<Link> links, String theme, String density, boolean motion) {
        public String summary() {
            return links.isEmpty()
                    ? "暂无待办"
                    : links.stream().map(Link::name).collect(Collectors.joining("   ·   "));
        }
    }

    record Entry(
            String kind, String id, String name, String detail, String command, String coords) {
        boolean available() {
            return !command.isEmpty();
        }

        boolean canSave() {
            return Set.of("facility", "player", "shop", "feature").contains(kind);
        }

        String group() {
            return switch (kind) {
                case "facility" -> "设施";
                case "player" -> "玩家";
                case "shop" -> "商品";
                case "company" -> "公司";
                case "task" -> "任务";
                default -> "入口";
            };
        }
    }

    static final List<Entry> FEATURES =
            List.of(
                    feature("monthly", "我的月报", "monthly"),
                    feature("hall", "荣誉殿堂", "chronicle hall"),
                    feature("timeline", "服务器时间轴", "chronicle timeline"),
                    feature("weekly", "服务器周报", "weekly"),
                    feature("mail", "邮局与信件", "mail"),
                    feature("facility", "设施管理", "facility"),
                    feature("materials", "物资导航", "facility lookup"),
                    feature("todo", "报修待办", "facility todo"),
                    feature("shop", "系统商店", "shop"),
                    feature("auction", "拍卖场", "shop auction"),
                    feature("event", "社区活动", "event"),
                    feature("profile", "个人主页", "profile"),
                    feature("album", "收藏图鉴", "profile album"),
                    feature("honor", "我的称号", "honor"),
                    feature("task", "任务大厅", "task"),
                    feature("challenge", "全服挑战", "task challenge"),
                    feature("market", "股票市场", "stock"),
                    feature("money", "个人投资报告", "stock record detail"),
                    feature("compare", "公司区间比较", "stock compare"),
                    feature("news", "公司新闻", "stock events"),
                    feature("checkin", "每日签到", "contribution ui checkin"),
                    feature("history", "账户流水", "contribution ui history self"),
                    feature("receipt", "贡献回执", "contribution ui activity"));

    private static Entry feature(String id, String name, String action) {
        return new Entry("feature", id, name, "/" + action, action, "");
    }

    public synchronized void forget(UUID player) {
        recent.remove(player);
    }

    public synchronized CompletableFuture<Focus> focus(UUID player, boolean refresh) {
        long now = System.nanoTime();
        Snapshot last = recent.get(player);
        if (last != null
                && !last.data.isCompletedExceptionally()
                && (!last.data.isDone() || (!refresh && now - last.at < 3_000_000_000L)))
            return last.data;
        var result = db.transaction(c -> readFocus(c, player));
        recent.put(player, new Snapshot(now, result));
        return result;
    }

    @FunctionalInterface
    private interface Row {
        void accept(ResultSet row) throws SQLException;
    }

    private static void rows(Connection c, String sql, Row callback, Object... args)
            throws SQLException {
        try (var q = c.prepareStatement(sql)) {
            int i = 0;
            for (var v : args)
                if (v instanceof UUID id) q.setBytes(++i, uuidBytes(id));
                else q.setObject(++i, v);
            try (var r = q.executeQuery()) {
                while (r.next()) callback.accept(r);
            }
        }
    }

    private static String label(String key) {
        var goal = TaskGoal.find(key);
        return goal == null ? "任务" : goal.label();
    }

    static Focus readFocus(Connection c, UUID player) throws SQLException {
        long now = ChronicleService.time(c);
        var links = new ArrayList<Link>();
        rows(
                c,
                """
                SELECT COUNT(*) FROM post_letter l LEFT JOIN post_receipt r
                 ON r.letter_id=l.letter_id AND r.player_uuid=?
                 WHERE (l.receiver_uuid=? OR l.receiver_uuid IS NULL) AND r.letter_id IS NULL
                """,
                r -> {
                    if (r.getLong(1) > 0) links.add(new Link("未读 " + r.getLong(1), "mail unread"));
                },
                player,
                player);
        rows(
                c,
                "SELECT goal_key,progress_count,target_count,task_id FROM verified_task WHERE"
                        + " worker_slot=? AND phase='TAKEN' AND expires_at>?",
                r ->
                        links.add(
                                new Link(
                                        label(r.getString(1))
                                                + " "
                                                + r.getInt(2)
                                                + "/"
                                                + r.getInt(3),
                                        "task detail " + r.getLong(4))),
                player,
                now);
        rows(
                c,
                """
                SELECT COUNT(*),MIN(repair_id) FROM facility_repair r JOIN landmark l ON r.landmark_id=l.landmark_id
                 WHERE assignee_uuid=? AND closed_at IS NULL AND archived=0
                """,
                r -> {
                    long n = r.getLong(1);
                    if (n > 0)
                        links.add(
                                new Link(
                                        "待修 " + n,
                                        n == 1
                                                ? "facility ticket " + r.getLong(2)
                                                : "facility todo"));
                },
                player);
        rows(
                c,
                """
                SELECT title,starts_at,e.event_id FROM server_event_guest g JOIN server_event e ON g.event_id=e.event_id
                 WHERE g.player_uuid=? AND e.cancelled=FALSE AND e.ends_at>? ORDER BY e.starts_at,e.event_id LIMIT 1
                """,
                r -> {
                    long remain = r.getLong(2) - now;
                    links.add(
                            new Link(
                                    (remain <= 0
                                                    ? "进行中 "
                                                    : remain >= 86400
                                                            ? remain / 86400 + " 天后 "
                                                            : remain >= 3600
                                                                    ? remain / 3600 + " 小时后 "
                                                                    : Math.ceilDiv(remain, 60)
                                                                            + " 分钟后 ")
                                            + r.getString(1),
                                    "event view " + r.getLong(3)));
                },
                player,
                now);
        var settings = new HashMap<String, String>();
        rows(
                c,
                "SELECT slot_name,choice_key FROM player_decoration WHERE player_uuid=?",
                r -> settings.put(r.getString(1), r.getString(2)),
                player);
        return new Focus(
                List.copyOf(links),
                settings.getOrDefault("theme", "jade"),
                settings.getOrDefault("density", "normal"),
                !"still".equals(settings.get("motion")));
    }

    private static String pattern(String text) {
        return "%"
                + text.toLowerCase(Locale.ROOT)
                        .replace("!", "!!")
                        .replace("%", "!%")
                        .replace("_", "!_")
                + "%";
    }

    private static Entry facility(ResultSet r) throws SQLException {
        String xyz = r.getInt(5) + " " + r.getInt(6) + " " + r.getInt(7);
        return new Entry(
                "facility",
                r.getString(1),
                r.getString(2),
                r.getString(3) + " · " + r.getString(4) + " · " + xyz,
                "facility view " + r.getLong(1),
                xyz);
    }

    private static Entry offer(ResultSet r) throws SQLException {
        return new Entry(
                "shop",
                r.getString(1),
                r.getString(2),
                String.format(Locale.ROOT, "%,d 点  ·  %s", r.getInt(3), r.getString(4)),
                "shop preview " + r.getLong(1),
                "");
    }

    private static void profile(List<Entry> results, ResultSet r) throws SQLException {
        String name = r.getString(2);
        if (!AccountIdentityService.isBotName(name) && name.matches("[a-zA-Z0-9_]{1,16}"))
            results.add(
                    new Entry(
                            "player",
                            bytesUuid(r.getBytes(1)).toString(),
                            name,
                            "个人主页",
                            "profile view " + name,
                            ""));
    }

    private static final String FACILITIES =
            "SELECT landmark_id,name,server_id,dimension_id,block_x,block_y,block_z FROM landmark"
                    + " WHERE archived=0 AND ";
    private static final String GOODS =
            "SELECT offer_id,name,price,description FROM shop_offer WHERE listed=TRUE AND ";
    private static final String PLAYERS =
            "SELECT player_uuid,player_name FROM contribution_account WHERE ";

    static List<Entry> search(Connection c, UUID player, String keyword) throws SQLException {
        String text = keyword.strip().toLowerCase(Locale.ROOT);
        if (text.isEmpty()) return FEATURES;
        if (text.length() > 32) throw new IllegalArgumentException("关键词最多 32 个字符");
        var matches = new ArrayList<Entry>();
        FEATURES.stream()
                .filter(e -> e.name.contains(text) || e.command.contains(text))
                .forEach(matches::add);
        String like = pattern(text);
        for (var hit : cn.contribution.landmark.MaterialNavigation.search(c, text, true, 0, 6)) {
            boolean product = !hit.match().equals("设施名称");
            matches.add(
                    new Entry(
                            "facility",
                            Long.toString(hit.id()),
                            hit.name(),
                            hit.summary(),
                            (product ? "facility manual " : "facility view ") + hit.id(),
                            product ? hit.pickup() : hit.position()));
        }
        rows(
                c,
                GOODS + "LOWER(name) LIKE ? ESCAPE '!' ORDER BY sort_order,offer_id LIMIT 6",
                r -> matches.add(offer(r)),
                like);
        // Player names are ASCII on both storage engines. Binding Chinese text to
        // MySQL ascii_bin can fail even when no player name could possibly match.
        if (text.matches("[a-z0-9_]{1,16}"))
            rows(
                    c,
                    PLAYERS
                            + "player_name_normalized LIKE ? ESCAPE '!' AND player_name_normalized"
                            + " NOT LIKE 'bot!_%' ESCAPE '!' ORDER BY player_name_normalized LIMIT"
                            + " 6",
                    r -> profile(matches, r),
                    like);
        int tasks = 0;
        for (var card :
                cn.contribution.task.TaskService.visibleOffers(
                        c, player, ChronicleService.time(c))) {
            if (!card.goal().label().contains(text)
                    && !card.goal().key().contains(text)
                    && !card.publisher().toLowerCase(Locale.ROOT).contains(text)) continue;
            matches.add(
                    new Entry(
                            "task",
                            Long.toString(card.id()),
                            card.goal().label() + " × " + card.target(),
                            card.publisher() + " · 报酬 " + card.reward() + " 点",
                            "task detail " + card.id(),
                            ""));
            if (++tasks >= 6) break;
        }
        rows(
                c,
                "SELECT l.stock_id,l.item_name,l.price FROM stock_listing l JOIN stock_company f ON"
                    + " l.stock_id=f.stock_id WHERE l.status='ACTIVE' AND LOWER(l.item_name) LIKE ?"
                    + " ESCAPE '!' ORDER BY l.stock_id LIMIT 6",
                r ->
                        matches.add(
                                new Entry(
                                        "company",
                                        r.getString(1),
                                        r.getString(2),
                                        "现价 " + r.getInt(3) + " 点",
                                        "stock report " + r.getLong(1),
                                        "")),
                like);
        return List.copyOf(matches);
    }

    CompletableFuture<List<Entry>> search(UUID player, String text) {
        return db.transaction(c -> search(c, player, text));
    }

    private record Key(String kind, String id) {}

    static List<Entry> saved(Connection c, UUID player) throws SQLException {
        var keys = new ArrayList<Key>();
        rows(
                c,
                "SELECT kind,target_id FROM player_bookmark WHERE player_uuid=? ORDER BY saved_at"
                        + " DESC,kind,target_id LIMIT "
                        + LIMIT,
                r -> keys.add(new Key(r.getString(1), r.getString(2))),
                player);
        var catalog = new ArrayList<>(FEATURES);
        // Resolve all live targets in at most three indexed queries.
        for (String kind : List.of("shop", "facility", "player")) {
            var ids = keys.stream().filter(k -> k.kind.equals(kind)).map(k -> idParam(k)).toArray();
            if (ids.length == 0) continue;
            String in = " IN (" + String.join(",", Collections.nCopies(ids.length, "?")) + ")";
            switch (kind) {
                case "shop" -> rows(c, GOODS + "offer_id" + in, r -> catalog.add(offer(r)), ids);
                case "facility" ->
                        rows(
                                c,
                                FACILITIES + "landmark_id" + in,
                                r -> catalog.add(facility(r)),
                                ids);
                case "player" ->
                        rows(c, PLAYERS + "player_uuid" + in, r -> profile(catalog, r), ids);
            }
        }
        Map<Key, Entry> live = new HashMap<>();
        catalog.forEach(e -> live.put(new Key(e.kind, e.id), e));
        return keys.stream()
                .map(
                        k ->
                                live.getOrDefault(
                                        k,
                                        new Entry(
                                                k.kind,
                                                k.id,
                                                switch (k.kind) {
                                                    case "facility" -> "已归档或已删除 #" + k.id;
                                                    case "shop" -> "已下架 #" + k.id;
                                                    default -> "目标已不可用";
                                                },
                                                "可移除这条收藏",
                                                "",
                                                "")))
                .toList();
    }

    private static Object idParam(Key key) {
        return key.kind.equals("player") ? UUID.fromString(key.id) : Long.valueOf(key.id);
    }

    CompletableFuture<List<Entry>> saved(UUID id) {
        return db.transaction(c -> saved(c, id));
    }

    private static boolean lock(Connection c, UUID id) throws SQLException {
        try (var q =
                c.prepareStatement(
                        "SELECT player_uuid FROM contribution_account WHERE player_uuid=? FOR"
                                + " UPDATE")) {
            q.setBytes(1, uuidBytes(id));
            try (var r = q.executeQuery()) {
                return r.next();
            }
        }
    }

    static String update(Connection c, UUID id, Entry e, boolean add) throws SQLException {
        if (!e.canSave() || !lock(c, id)) return "请先开通账户或选择可收藏的目标";
        if (add) {
            boolean valid =
                    switch (e.kind) {
                        case "feature" -> FEATURES.contains(e);
                        case "facility" ->
                                exists(c, FACILITIES + "landmark_id=?", Long.parseLong(e.id));
                        case "shop" -> exists(c, GOODS + "offer_id=?", Long.parseLong(e.id));
                        case "player" ->
                                exists(
                                        c,
                                        PLAYERS
                                                + "player_uuid=? AND player_name_normalized NOT"
                                                + " LIKE 'bot!_%' ESCAPE '!'",
                                        UUID.fromString(e.id));
                        default -> false;
                    };
            if (!valid) return "目标已不可用";
            try (var q =
                    c.prepareStatement(
                            "SELECT kind,target_id FROM player_bookmark WHERE player_uuid=? FOR"
                                    + " UPDATE")) {
                q.setBytes(1, uuidBytes(id));
                int count = 0;
                try (var r = q.executeQuery()) {
                    while (r.next()) {
                        if (r.getString(1).equals(e.kind) && r.getString(2).equals(e.id))
                            return "已收藏";
                        count++;
                    }
                }
                if (count >= LIMIT) return "最多收藏 " + LIMIT + " 项，请先移除一项";
            }
        }
        try (var q =
                c.prepareStatement(
                        add
                                ? "INSERT INTO player_bookmark(player_uuid,kind,target_id,saved_at)"
                                        + " VALUES(?,?,?,?)"
                                : "DELETE FROM player_bookmark WHERE player_uuid=? AND kind=? AND"
                                        + " target_id=?")) {
            q.setBytes(1, uuidBytes(id));
            q.setString(2, e.kind);
            q.setString(3, e.id);
            if (add) q.setLong(4, ChronicleService.time(c));
            q.executeUpdate();
        }
        return add ? "已收藏" : "已移除";
    }

    private static boolean exists(Connection c, String sql, Object param) throws SQLException {
        try (var q = c.prepareStatement(sql)) {
            if (param instanceof UUID id) q.setBytes(1, uuidBytes(id));
            else q.setObject(1, param);
            try (var r = q.executeQuery()) {
                return r.next();
            }
        }
    }

    CompletableFuture<String> update(UUID id, Entry e, boolean add) {
        return db.transaction(c -> update(c, id, e, add));
    }

    static final List<String> THEMES = List.of("jade", "copper", "amethyst");

    static boolean customize(Connection c, UUID id, String choice) throws SQLException {
        String slot =
                THEMES.contains(choice)
                        ? "theme"
                        : Set.of("animate", "still").contains(choice) ? "motion" : "density";
        if (slot.equals("density") && !Set.of("normal", "compact").contains(choice)) return false;
        if (!lock(c, id)) return false;
        try (var del =
                        c.prepareStatement(
                                "DELETE FROM player_decoration WHERE player_uuid=? AND"
                                        + " slot_name=?");
                var ins =
                        c.prepareStatement(
                                "INSERT INTO player_decoration(player_uuid,slot_name,choice_key)"
                                        + " VALUES(?,?,?)")) {
            del.setBytes(1, uuidBytes(id));
            del.setString(2, slot);
            del.executeUpdate();
            ins.setBytes(1, uuidBytes(id));
            ins.setString(2, slot);
            ins.setString(3, choice);
            ins.executeUpdate();
        }
        return true;
    }

    CompletableFuture<Focus> customize(UUID id, String choice) {
        return db.transaction(
                        c -> {
                            if (!customize(c, id, choice))
                                throw new IllegalArgumentException("无法保存设置");
                            return readFocus(c, id);
                        })
                .whenComplete((focus, error) -> forget(id));
    }
}
