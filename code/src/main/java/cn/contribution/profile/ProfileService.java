package cn.contribution.profile;

import static cn.contribution.account.AccountService.bytesUuid;
import static cn.contribution.account.AccountService.uuidBytes;

import cn.contribution.config.ServerConfig;
import cn.contribution.database.DatabaseService;
import cn.contribution.industry.BuiltInIndustry;
import cn.contribution.profile.ProfileStore.Settings;
import cn.contribution.shop.Cosmetic;
import cn.contribution.title.TitleService;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** All profile data lives in the shared database. Only an explicit request reads a wall. */
public final class ProfileService {
    static final int PAGE_SIZE = 5;
    static final int MAX_PAGE = 10000;
    static final int MESSAGE_LENGTH = 120;
    static final int TAGLINE_LENGTH = 64;
    private static final int COOLDOWN = 30;
    private static final Set<String> REACTIONS = Set.of("like", "dislike", "question", "off");
    private final DatabaseService db;
    private final TitleService titles;

    public record Member(UUID id, String name) {}

    public static Member correspondent(Connection c, UUID id, String name, boolean lock)
            throws SQLException {
        return ProfileStore.find(c, id, name, lock);
    }

    public static Member lockCorrespondents(Connection c, UUID sender, String name)
            throws SQLException {
        return ProfileStore.lockPair(c, sender, name);
    }

    public static boolean muted(Connection c, UUID player) throws SQLException {
        return ProfileStore.settings(c, player, true).muted();
    }

    public record Post(long number, Member author, String text, long timestamp) {}

    public record Ratings(long likes, long dislikes, long questions, String mine) {}

    public record Stats(long placed, long mined, long income, String specialty) {}

    public record Page(
            Member owner,
            boolean self,
            String tagline,
            boolean shared,
            boolean accepting,
            String title,
            List<String> display,
            cn.contribution.stock.MarketInsights.Badge shareholder,
            Stats stats,
            Ratings ratings,
            List<Post> posts,
            int page,
            boolean more) {}

    public record Result(boolean ok, String message, String target) {}

    public ProfileService(DatabaseService db, ServerConfig config) {
        this.db = db;
        this.titles = new TitleService(db);
    }

    public static boolean hasIdentity(Connection c, UUID owner) throws SQLException {
        return ProfileStore.associated(c, owner);
    }

    public static void moveIdentity(Connection c, UUID from, UUID to) throws SQLException {
        ProfileStore.migrate(c, from, to);
    }

    public static boolean canSeeCollection(Connection c, UUID owner, UUID visitor)
            throws SQLException {
        return owner != null
                && visitor != null
                && (owner.equals(visitor) || ProfileStore.settings(c, owner, false).shared());
    }

    /** The public view deliberately omits exact statistics, private holdings and balances. */
    public CompletableFuture<Page> page(UUID viewer, String name, int requested) {
        return db.transaction(
                c -> {
                    Member owner = ProfileStore.find(c, name == null ? viewer : null, name, false);
                    if (owner == null) return null;
                    UUID id = owner.id();
                    boolean self = id.equals(viewer);
                    Settings settings = ProfileStore.settings(c, id, false);
                    int page = Math.clamp(requested, 1, MAX_PAGE);
                    var posts = posts(c, id, page);
                    boolean more = posts.size() > PAGE_SIZE && page < MAX_PAGE;
                    String title = "";
                    var display = new ArrayList<String>();
                    var extra = TitleService.extraDisplay(c, id);
                    if (extra != null) title = extra.name();
                    try (var q =
                            c.prepareStatement(
                                    "SELECT cosmetic_key FROM player_cosmetic WHERE player_uuid=?"
                                            + " AND equipped=TRUE ORDER BY cosmetic_key")) {
                        q.setBytes(1, uuidBytes(id));
                        try (var rows = q.executeQuery()) {
                            while (rows.next()) {
                                Cosmetic item = Cosmetic.catalog().get(rows.getString(1));
                                if (item == null || item.skin()) continue;
                                if (item.category().equals("称号")) {
                                    if (title.isEmpty()) title = item.name();
                                } else display.add(item.name());
                            }
                        }
                    }
                    return new Page(
                            owner,
                            self,
                            settings.tagline(),
                            settings.shared(),
                            settings.open(),
                            title,
                            List.copyOf(display),
                            cn.contribution.stock.MarketInsights.display(c, id),
                            self ? stats(c, id) : null,
                            ratings(c, id, viewer),
                            List.copyOf(posts.subList(0, Math.min(posts.size(), PAGE_SIZE))),
                            page,
                            more);
                });
    }

    private static Stats stats(Connection c, UUID player) throws SQLException {
        long placed = 0, mined = 0, income = 0;
        String industry = "暂无";
        try (var q =
                c.prepareStatement(
                        "SELECT s.total_placed,s.total_mined,a.total_income FROM"
                                + " contribution_account a LEFT JOIN player_activity_stats s ON"
                                + " s.player_uuid=a.player_uuid WHERE a.player_uuid=?")) {
            q.setBytes(1, uuidBytes(player));
            try (var r = q.executeQuery()) {
                if (r.next()) {
                    placed = r.getLong(1);
                    mined = r.getLong(2);
                    income = r.getLong(3);
                }
            }
        }
        try (var q =
                c.prepareStatement(
                        "SELECT industry_id FROM player_industry_stats WHERE player_uuid=? AND"
                                + " development>0 ORDER BY development DESC,industry_id LIMIT 1")) {
            q.setBytes(1, uuidBytes(player));
            try (var r = q.executeQuery()) {
                if (r.next())
                    for (var item : BuiltInIndustry.values())
                        if (("contribution:" + item.path()).equals(r.getString(1)))
                            industry = item.displayName();
            }
        }
        return new Stats(placed, mined, income, industry);
    }

    private static Ratings ratings(Connection c, UUID owner, UUID viewer) throws SQLException {
        try (var q =
                c.prepareStatement(
                        "SELECT SUM(CASE WHEN kind='like' THEN 1 ELSE 0 END), SUM(CASE WHEN"
                            + " kind='dislike' THEN 1 ELSE 0 END), SUM(CASE WHEN kind='question'"
                            + " THEN 1 ELSE 0 END), MAX(CASE WHEN visitor_uuid=? THEN kind ELSE ''"
                            + " END) FROM profile_reaction WHERE owner_uuid=?")) {
            q.setBytes(1, uuidBytes(viewer));
            q.setBytes(2, uuidBytes(owner));
            try (var r = q.executeQuery()) {
                r.next();
                return new Ratings(
                        r.getLong(1),
                        r.getLong(2),
                        r.getLong(3),
                        r.getString(4) == null ? "" : r.getString(4));
            }
        }
    }

    private static List<Post> posts(Connection c, UUID owner, int page) throws SQLException {
        var result = new ArrayList<Post>();
        try (var q =
                c.prepareStatement(
                        "SELECT p.post_id,p.author_uuid,a.player_name,p.message,p.posted_at FROM"
                            + " profile_post p JOIN contribution_account a ON"
                            + " a.player_uuid=p.author_uuid WHERE p.owner_uuid=? ORDER BY p.post_id"
                            + " DESC LIMIT ? OFFSET ?")) {
            q.setBytes(1, uuidBytes(owner));
            q.setInt(2, PAGE_SIZE + 1);
            q.setInt(3, (page - 1) * PAGE_SIZE);
            try (var r = q.executeQuery()) {
                while (r.next()) {
                    var author = new Member(bytesUuid(r.getBytes(2)), r.getString(3));
                    result.add(new Post(r.getLong(1), author, r.getString(4), r.getLong(5)));
                }
            }
        }
        return result;
    }

    public CompletableFuture<ProfileAlbum> album(UUID viewer, String name, String section) {
        return db.transaction(
                        c -> {
                            Member owner =
                                    ProfileStore.find(c, name == null ? viewer : null, name, false);
                            if (owner == null || !canSeeCollection(c, owner.id(), viewer))
                                return null;
                            return ProfileAlbum.load(c, owner, viewer, section);
                        })
                .thenCompose(
                        album -> {
                            if (album == null || !album.includesTitles())
                                return CompletableFuture.completedFuture(album);
                            return titles.board(album.owner().id()).thenApply(album::withTitles);
                        });
    }

    // Reject line breaks, embedded formatting, text-direction overrides and malformed surrogate
    // pairs.
    public static boolean printable(String text, int length) {
        return text != null
                && !text.isBlank()
                && text.length() <= length
                && text.codePoints()
                        .noneMatch(
                                ch ->
                                        Character.isISOControl(ch)
                                                || Character.getType(ch) == Character.FORMAT
                                                || Character.getType(ch) == Character.SURROGATE
                                                || Character.getType(ch) == Character.LINE_SEPARATOR
                                                || Character.getType(ch)
                                                        == Character.PARAGRAPH_SEPARATOR
                                                || ch == 0xa7);
    }

    private static Result fail(String message) {
        return new Result(false, message, null);
    }

    private static Result ok(String message, String target) {
        return new Result(true, message, target);
    }

    public CompletableFuture<Result> post(UUID author, String name, String text) {
        if (!printable(text, MESSAGE_LENGTH))
            return CompletableFuture.completedFuture(fail("留言限 1 至 120 字，不能包含换行或格式控制符。"));
        return db.transaction(
                c -> {
                    Member owner = ProfileStore.lockPair(c, author, name);
                    if (owner == null) return fail("只能给其他玩家的有效主页留言。");
                    Settings target = ProfileStore.settings(c, owner.id(), true);
                    if (!target.open()) return fail("对方已关闭新留言。");
                    Settings mine = ProfileStore.settings(c, author, true);
                    if (mine.muted()) return fail("管理员已暂停你的主页互动。");
                    long now = ProfileStore.now(c);
                    if (now - mine.lastPost() < COOLDOWN) return fail("每 30 秒可留言一次，换服也会保留冷却。");
                    try (var q =
                            c.prepareStatement(
                                    "INSERT INTO"
                                        + " profile_post(owner_uuid,author_uuid,message,posted_at)"
                                        + " VALUES(?,?,?,?)")) {
                        q.setBytes(1, uuidBytes(owner.id()));
                        q.setBytes(2, uuidBytes(author));
                        q.setString(3, text.strip());
                        q.setLong(4, now);
                        q.executeUpdate();
                    }
                    ProfileStore.save(
                            c,
                            author,
                            new Settings(
                                    mine.tagline(), mine.shared(), mine.open(), mine.muted(), now));
                    cn.contribution.mail.PostOffice.send(
                            c,
                            owner.id(),
                            "comment:" + UUID.randomUUID(),
                            "profile",
                            "主页收到新留言",
                            "有玩家在你的主页留言。打开主页查看仍然公开的内容。",
                            "profile");
                    return ok("已在 " + owner.name() + " 的主页公开留言。", owner.name());
                });
    }

    /** Desired state, not a blind toggle. Repeating the same stale button is harmless. */
    public CompletableFuture<Result> react(UUID visitor, String name, String kind) {
        if (kind == null || !REACTIONS.contains(kind))
            return CompletableFuture.completedFuture(fail("没有这种表态。"));
        return db.transaction(
                c -> {
                    Member owner = ProfileStore.lockPair(c, visitor, name);
                    if (owner == null) return fail("只能对其他玩家的有效主页表态。");
                    boolean remove = kind.equals("off");
                    if (!remove && ProfileStore.settings(c, visitor, true).muted())
                        return fail("管理员已暂停你的主页互动。");
                    try (var q =
                            c.prepareStatement(
                                    remove
                                            ? "DELETE FROM profile_reaction WHERE owner_uuid=? AND"
                                                    + " visitor_uuid=?"
                                            : "INSERT INTO"
                                                  + " profile_reaction(owner_uuid,visitor_uuid,kind)"
                                                  + " VALUES(?,?,?) ON DUPLICATE KEY UPDATE"
                                                  + " kind=VALUES(kind)")) {
                        q.setBytes(1, uuidBytes(owner.id()));
                        q.setBytes(2, uuidBytes(visitor));
                        if (!remove) q.setString(3, kind);
                        q.executeUpdate();
                    }
                    return ok(remove ? "已取消表态。" : "已更新表态。", owner.name());
                });
    }

    public CompletableFuture<Result> remove(UUID actor, long postId, boolean admin) {
        return db.transaction(
                c -> {
                    if (ProfileStore.find(c, actor, null, true) == null) return fail("没有有效账户。");
                    UUID owner;
                    try (var q =
                            c.prepareStatement(
                                    "SELECT owner_uuid,author_uuid FROM profile_post WHERE"
                                            + " post_id=? FOR UPDATE")) {
                        q.setLong(1, postId);
                        try (var r = q.executeQuery()) {
                            if (!r.next()) return fail("留言已不存在。");
                            owner = bytesUuid(r.getBytes(1));
                            if (!admin
                                    && !actor.equals(owner)
                                    && !actor.equals(bytesUuid(r.getBytes(2))))
                                return fail("只能删除自己写的留言或自己主页上的留言。");
                        }
                    }
                    try (var q = c.prepareStatement("DELETE FROM profile_post WHERE post_id=?")) {
                        q.setLong(1, postId);
                        q.executeUpdate();
                    }
                    Member page = ProfileStore.find(c, owner, null, false);
                    return ok("已删除留言。", page == null ? null : page.name());
                });
    }

    public CompletableFuture<Result> signature(UUID actor, String signature) {
        if (signature == null || !signature.isEmpty() && !printable(signature, TAGLINE_LENGTH))
            return CompletableFuture.completedFuture(fail("签名限 1 至 64 字，不能包含换行或格式控制符。"));
        return db.transaction(
                c -> {
                    var member = ProfileStore.find(c, actor, null, true);
                    if (member == null) return fail("没有有效账户。");
                    var s = ProfileStore.settings(c, actor, true);
                    if (s.muted() && !signature.isEmpty()) return fail("管理员已暂停你的主页互动。");
                    ProfileStore.save(
                            c,
                            actor,
                            new Settings(
                                    signature.strip(),
                                    s.shared(),
                                    s.open(),
                                    s.muted(),
                                    s.lastPost()));
                    return ok(signature.isEmpty() ? "已清除签名。" : "已更新公开签名。", member.name());
                });
    }

    public CompletableFuture<Result> setting(UUID actor, String key, boolean on) {
        if (!"album".equals(key) && !"comments".equals(key))
            return CompletableFuture.completedFuture(fail("没有此主页设置。"));
        return db.transaction(
                c -> {
                    var member = ProfileStore.find(c, actor, null, true);
                    if (member == null) return fail("没有有效账户。");
                    var s = ProfileStore.settings(c, actor, true);
                    boolean album = key.equals("album");
                    ProfileStore.save(
                            c,
                            actor,
                            new Settings(
                                    s.tagline(),
                                    album ? on : s.shared(),
                                    album ? s.open() : on,
                                    s.muted(),
                                    s.lastPost()));
                    return ok(
                            album
                                    ? (on ? "已公开图鉴、股东纪念册和活动纪念票。" : "图鉴和纪念册已设为仅自己可见。")
                                    : (on ? "已允许新留言。" : "已关闭新留言，已有留言仍可见。"),
                            member.name());
                });
    }

    public CompletableFuture<Result> mute(String name, boolean muted) {
        return db.transaction(
                c -> {
                    var member = ProfileStore.find(c, null, name, true);
                    if (member == null) return fail("没有这个玩家的贡献值账户。");
                    var s = ProfileStore.settings(c, member.id(), true);
                    ProfileStore.save(
                            c,
                            member.id(),
                            new Settings(
                                    muted ? "" : s.tagline(),
                                    s.shared(),
                                    s.open(),
                                    muted,
                                    s.lastPost()));
                    return ok(
                            member.name() + (muted ? " 已暂停主页互动，签名已清空。" : " 已恢复主页互动。"),
                            member.name());
                });
    }
}
