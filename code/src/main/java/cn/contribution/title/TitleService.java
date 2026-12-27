package cn.contribution.title;

import static cn.contribution.account.AccountService.bytesUuid;
import static cn.contribution.account.AccountService.uuidBytes;

import cn.contribution.account.AccountIdentityService;
import cn.contribution.database.DatabaseService;
import cn.contribution.shop.Cosmetic;
import cn.contribution.title.TitleCatalog.Entry;
import cn.contribution.title.TitleCatalog.Kind;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** No tick listener, progress counters or server-local eligibility cache. */
public final class TitleService {
    private static final long UNITS_PER_CREDIT = 20_000L; // player_activity_credit.earned_units
    private static final List<Entry> SHOP =
            TitleCatalog.entries().values().stream().filter(e -> e.kind() == Kind.SHOP).toList();
    private final DatabaseService database;

    public record Status(Entry title, long progress, boolean available, boolean selected) {
        public boolean active() {
            return selected && available;
        }
    }

    public record Board(List<Status> entries) {
        public Status current() {
            return entries.stream().filter(Status::selected).findFirst().orElse(null);
        }

        public Status find(String key) {
            return entries.stream()
                    .filter(s -> s.title().key().equals(key))
                    .findFirst()
                    .orElse(null);
        }
    }

    public record Result(boolean success, String message) {}

    public TitleService(DatabaseService database) {
        this.database = database;
    }

    public CompletableFuture<Board> board(UUID player) {
        return database.transaction(c -> load(c, player, false));
    }

    /** Public cards expose just the voluntarily worn label. Eligibility stays private. */
    public CompletableFuture<Cosmetic> card(UUID player) {
        return database.transaction(
                c -> {
                    var board = load(c, player, true);
                    var status = board.current();
                    return status != null && status.active() ? status.title().display() : null;
                });
    }

    /** Called inside the existing showcase transaction, after reading equipped shop products. */
    public static Cosmetic extraDisplay(Connection c, UUID player) throws SQLException {
        try (var query =
                c.prepareStatement(
                        "SELECT title_key FROM player_title_equipment WHERE player_uuid=?")) {
            query.setBytes(1, uuidBytes(player));
            try (var rows = query.executeQuery()) {
                if (!rows.next()) return null;
            }
        }
        var current = load(c, player, true).current();
        return current != null && current.active() && current.title().kind() != Kind.SHOP
                ? current.title().display()
                : null;
    }

    private static Board load(Connection c, UUID player, boolean onlyWorn) throws SQLException {
        byte[] id = uuidBytes(player);
        long income, placed, mined, activity;
        String selected;
        try (var q =
                c.prepareStatement(
                        "SELECT"
                            + " a.total_income,s.total_placed,s.total_mined,p.earned_units,t.title_key"
                            + " FROM contribution_account a LEFT JOIN player_activity_stats s ON"
                            + " s.player_uuid=a.player_uuid LEFT JOIN player_activity_credit p ON"
                            + " p.player_uuid=a.player_uuid LEFT JOIN player_title_equipment t ON"
                            + " t.player_uuid=a.player_uuid WHERE a.player_uuid=? AND"
                            + " LEFT(a.player_name_normalized,4)<>'bot_'")) {
            q.setBytes(1, id);
            try (var r = q.executeQuery()) {
                if (!r.next()) return new Board(List.of());
                income = r.getLong(1);
                placed = r.getLong(2);
                mined = r.getLong(3);
                activity = r.getLong(4) / UNITS_PER_CREDIT;
                selected = r.getString(5);
            }
        }
        Set<String> purchased = new HashSet<>();
        if (!onlyWorn || selected == null) {
            try (var q =
                    c.prepareStatement(
                            "SELECT cosmetic_key,equipped FROM player_cosmetic WHERE player_uuid=?"
                                    + " AND cosmetic_key LIKE 'vanity/%' ORDER BY cosmetic_key")) {
                q.setBytes(1, id);
                try (var r = q.executeQuery()) {
                    while (r.next()) {
                        String key = r.getString(1);
                        purchased.add(key);
                        if (r.getBoolean(2) && selected == null) {
                            for (Entry e : SHOP)
                                if (e.display().key().equals(key)) selected = e.key();
                        }
                    }
                }
            }
        }
        Entry worn = selected == null ? null : TitleCatalog.entries().get(selected);
        if (onlyWorn && worn == null) return new Board(List.of());
        Set<String> grants = new HashSet<>();
        if (!onlyWorn || worn.kind() == Kind.MANUAL) {
            try (var q =
                    c.prepareStatement(
                            "SELECT title_key FROM player_title_grant WHERE player_uuid=?")) {
                q.setBytes(1, id);
                try (var r = q.executeQuery()) {
                    while (r.next()) grants.add(r.getString(1));
                }
            }
        }
        Map<String, Long> industries = new HashMap<>();
        if (!onlyWorn || worn.kind() == Kind.INDUSTRY) {
            try (var q =
                    c.prepareStatement(
                            "SELECT industry_id,development FROM player_industry_stats WHERE"
                                    + " player_uuid=?")) {
                q.setBytes(1, id);
                try (var r = q.executeQuery()) {
                    while (r.next()) industries.put(r.getString(1), r.getLong(2));
                }
            }
        }
        long rank =
                income > 0 && (!onlyWorn || worn.kind() == Kind.RANK) ? incomeRank(c, player) : 0;
        var result = new ArrayList<Status>();
        for (var e : TitleCatalog.entries().values()) {
            if (onlyWorn && e != worn) continue;
            long value =
                    switch (e.kind()) {
                        case INCOME -> income;
                        case RANK -> rank;
                        case PLACED -> placed;
                        case MINED -> mined;
                        case ACTIVITY -> activity;
                        case INDUSTRY -> industries.getOrDefault(e.industry(), 0L);
                        case MANUAL, SHOP -> 0;
                    };
            boolean eligible =
                    switch (e.kind()) {
                        case RANK -> rank > 0 && rank <= e.target();
                        case MANUAL -> grants.contains(e.key());
                        case SHOP -> purchased.contains(e.display().key());
                        default -> value >= e.target();
                    };
            result.add(new Status(e, value, eligible, e.key().equals(selected)));
        }
        return new Board(List.copyOf(result));
    }

    // Same UUID tie-break as the public leaderboard. Its top ten uses the existing V19 index.
    private static int incomeRank(Connection c, UUID player) throws SQLException {
        try (var q =
                        c.prepareStatement(
                                "SELECT player_uuid FROM contribution_account WHERE total_income>0"
                                        + " AND LEFT(player_name_normalized,4)<>'bot_'"
                                        + " ORDER BY total_income DESC, player_uuid ASC LIMIT 10");
                var rows = q.executeQuery()) {
            for (int rank = 1; rows.next(); rank++)
                if (player.equals(bytesUuid(rows.getBytes(1)))) return rank;
        }
        return 0;
    }

    public CompletableFuture<Result> equip(UUID player, String key) {
        if (key == null || !TitleCatalog.entries().containsKey(key))
            return CompletableFuture.completedFuture(new Result(false, "没有这个称号，请打开称号图鉴。"));
        return change(player, key);
    }

    public CompletableFuture<Result> clear(UUID player) {
        return change(player, null);
    }

    private CompletableFuture<Result> change(UUID player, String key) {
        return database.transaction(
                c -> {
                    if (!lockAccount(c, player)) return new Result(false, "当前账户不能使用称号。");
                    Entry title = null;
                    if (key != null) {
                        Status choice = load(c, player, false).find(key);
                        if (choice == null || !choice.available())
                            return new Result(false, "暂未满足该称号的条件，原有展示已保留。");
                        title = choice.title();
                    }
                    removePreference(c, player);
                    try (var q =
                            c.prepareStatement(
                                    "UPDATE player_cosmetic SET equipped=? WHERE player_uuid=? AND"
                                            + " cosmetic_key=?")) {
                        q.setBytes(2, uuidBytes(player));
                        for (var item : SHOP) {
                            q.setBoolean(1, item == title);
                            q.setString(3, item.display().key());
                            q.addBatch();
                        }
                        q.executeBatch();
                    }
                    if (title == null) return new Result(true, "已摘下称号，头顶名牌、展柜和名片不再显示。");
                    if (title.kind() != Kind.SHOP) {
                        try (var q =
                                c.prepareStatement(
                                        "INSERT INTO player_title_equipment (player_uuid,title_key)"
                                                + " VALUES (?,?)")) {
                            q.setBytes(1, uuidBytes(player));
                            q.setString(2, title.key());
                            q.executeUpdate();
                        }
                    }
                    return new Result(true, "已佩戴「" + title.name() + "」，头顶名牌、展柜和名片将公开展示。");
                });
    }

    private static boolean lockAccount(Connection c, UUID player) throws SQLException {
        try (var q =
                c.prepareStatement(
                        "SELECT player_name FROM contribution_account WHERE player_uuid=? FOR"
                                + " UPDATE")) {
            q.setBytes(1, uuidBytes(player));
            try (var r = q.executeQuery()) {
                return r.next() && !AccountIdentityService.isBotName(r.getString(1));
            }
        }
    }

    private static void removePreference(Connection c, UUID player) throws SQLException {
        try (var q = c.prepareStatement("DELETE FROM player_title_equipment WHERE player_uuid=?")) {
            q.setBytes(1, uuidBytes(player));
            q.executeUpdate();
        }
    }

    /** Both equip paths serialize on the same account row, including on another server. */
    public static void beforeShopEquip(Connection c, UUID player) throws SQLException {
        if (!lockAccount(c, player)) throw new SQLException("Missing title owner");
        removePreference(c, player);
    }

    public CompletableFuture<Result> administer(String playerName, String key, boolean grant) {
        Entry title = key == null ? null : TitleCatalog.entries().get(key);
        if (title == null || title.kind() != Kind.MANUAL)
            return CompletableFuture.completedFuture(
                    new Result(false, "只能管理特别授予类称号。用 /honor admin 查看可用编号。"));
        if (playerName == null
                || !playerName.matches("[A-Za-z0-9_]{3,16}")
                || AccountIdentityService.isBotName(playerName))
            return CompletableFuture.completedFuture(new Result(false, "请填写已有账户的完整玩家名。"));
        return database.transaction(
                c -> {
                    byte[] id;
                    String name;
                    try (var q =
                            c.prepareStatement(
                                    "SELECT player_uuid,player_name FROM contribution_account"
                                            + " WHERE player_name_normalized=? FOR UPDATE")) {
                        q.setString(1, playerName.toLowerCase(Locale.ROOT));
                        try (var r = q.executeQuery()) {
                            if (!r.next()) return new Result(false, "没有这个玩家的贡献值账户。");
                            id = r.getBytes(1);
                            name = r.getString(2);
                        }
                    }
                    int changed;
                    try (var q =
                            c.prepareStatement(
                                    grant
                                            ? "INSERT IGNORE INTO player_title_grant"
                                                    + " (player_uuid,title_key,granted_at) VALUES"
                                                    + " (?,?,CURRENT_TIMESTAMP(6))"
                                            : "DELETE FROM player_title_grant WHERE player_uuid=?"
                                                    + " AND title_key=?")) {
                        q.setBytes(1, id);
                        q.setString(2, key);
                        changed = q.executeUpdate();
                    }
                    if (!grant) {
                        try (var q =
                                c.prepareStatement(
                                        "DELETE FROM player_title_equipment WHERE player_uuid=? AND"
                                                + " title_key=?")) {
                            q.setBytes(1, id);
                            q.setString(2, key);
                            q.executeUpdate();
                        }
                    }
                    if (changed > 0)
                        cn.contribution.mail.PostOffice.send(
                                c,
                                cn.contribution.account.AccountService.bytesUuid(id),
                                "title:" + java.util.UUID.randomUUID(),
                                "award",
                                grant ? "收到管理员称号" : "称号已撤回",
                                (grant ? "管理员授予了你「" : "管理员撤回了「") + title.name() + "」。",
                                "honor");
                    String action =
                            grant ? (changed == 0 ? "已拥有" : "已获授") : (changed == 0 ? "未持有" : "已撤回");
                    return new Result(true, name + " · " + action + "「" + title.name() + "」");
                });
    }
}
