package cn.contribution.mail;

import static cn.contribution.account.AccountService.bytesUuid;
import static cn.contribution.account.AccountService.uuidBytes;

import cn.contribution.chronicle.ChronicleService;
import cn.contribution.database.DatabaseService;
import cn.contribution.profile.ProfileService;
import cn.contribution.profile.ProfileService.Member;

import net.minecraft.server.MinecraftServer;

import java.sql.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;

public final class MailService {
    static final int PAGE_SIZE = 6;
    static final Map<String, String> TABS = new LinkedHashMap<>();

    static {
        TABS.put("inbox", "收件箱");
        TABS.put("unread", "未读");
        TABS.put("letters", "玩家来信");
        TABS.put("notices", "系统通知");
        TABS.put("sent", "已寄出");
        TABS.put("archive", "已归档");
    }

    private final DatabaseService db;
    private final MailReminders reminders = new MailReminders();

    public MailService(DatabaseService db) {
        this.db = db;
    }

    record Letter(
            long id,
            String kind,
            UUID sender,
            String from,
            String to,
            String subject,
            String body,
            String destination,
            long timestamp,
            boolean unread,
            boolean filed,
            boolean mine) {}

    record Page(List<Letter> rows, boolean more, boolean accepts, long newest) {}

    record Draft(
            UUID token,
            UUID sender,
            Member target,
            String subject,
            String body,
            boolean broadcast) {}

    record Response(boolean ok, String text) {}

    private static Response error(String message) {
        return new Response(false, message);
    }

    private static final String BASE =
            " FROM post_letter l LEFT JOIN post_receipt r ON l.letter_id=r.letter_id AND"
                    + " r.player_uuid=? ";
    private static final String INBOX = "(l.receiver_uuid=? OR l.receiver_uuid IS NULL)";
    private static final String VISIBLE =
            "(l.sender_uuid=? OR l.receiver_uuid=? OR l.receiver_uuid IS NULL)";

    private static Letter letter(ResultSet r, UUID viewer) throws SQLException {
        var bytes = r.getBytes("sender_uuid");
        UUID from = bytes == null ? null : bytesUuid(bytes);
        return new Letter(
                r.getLong("letter_id"),
                r.getString("category"),
                from,
                r.getString("sender_name"),
                r.getString("receiver_name"),
                r.getString("subject"),
                r.getString("message"),
                r.getString("destination"),
                r.getTimestamp("posted_at", Calendar.getInstance(TimeZone.getTimeZone("UTC")))
                        .toInstant()
                        .getEpochSecond(),
                !viewer.equals(from) && r.getObject("filed") == null,
                r.getBoolean("filed"),
                viewer.equals(from));
    }

    private static Letter get(Connection c, UUID actor, long id) throws SQLException {
        try (var q =
                c.prepareStatement(
                        "SELECT l.*,r.filed" + BASE + " WHERE l.letter_id=? AND " + VISIBLE)) {
            var who = uuidBytes(actor);
            q.setBytes(1, who);
            q.setLong(2, id);
            q.setBytes(3, who);
            q.setBytes(4, who);
            try (var r = q.executeQuery()) {
                return r.next() ? letter(r, actor) : null;
            }
        }
    }

    private record Pref(boolean accepts, long last) {}

    private static Pref pref(Connection c, UUID viewer, boolean lock) throws SQLException {
        try (var q =
                c.prepareStatement(
                        "SELECT accept_letters,last_sent FROM post_preference WHERE player_uuid=?"
                                + (lock ? " FOR UPDATE" : ""))) {
            q.setBytes(1, uuidBytes(viewer));
            try (var r = q.executeQuery()) {
                return r.next() ? new Pref(r.getBoolean(1), r.getLong(2)) : new Pref(true, 0);
            }
        }
    }

    CompletableFuture<Page> page(UUID viewer, String tab, int page) {
        return db.transaction(
                c -> {
                    if (!TABS.containsKey(tab) || page < 1 || page > 100000)
                        throw new IllegalArgumentException("Unknown mail folder");
                    String where =
                            switch (tab) {
                                case "archive" -> VISIBLE + " AND r.filed=TRUE";
                                case "sent" ->
                                        "l.sender_uuid=? AND (r.filed IS NULL OR r.filed=FALSE)";
                                case "unread" -> INBOX + " AND r.letter_id IS NULL";
                                default ->
                                        INBOX
                                                + " AND (r.filed IS NULL OR r.filed=FALSE)"
                                                + switch (tab) {
                                                    case "letters" -> " AND l.category='letter'";
                                                    case "notices" -> " AND l.category<>'letter'";
                                                    default -> "";
                                                };
                            };
                    var list = new ArrayList<Letter>();
                    try (var q =
                            c.prepareStatement(
                                    "SELECT l.*,r.filed"
                                            + BASE
                                            + " WHERE "
                                            + where
                                            + " ORDER BY l.letter_id DESC LIMIT 7 OFFSET ?")) {
                        int i = 1;
                        var who = uuidBytes(viewer);
                        q.setBytes(i++, who);
                        q.setBytes(i++, who);
                        if (tab.equals("archive")) q.setBytes(i++, who);
                        q.setLong(i, (page - 1L) * PAGE_SIZE);
                        try (var r = q.executeQuery()) {
                            while (r.next()) list.add(letter(r, viewer));
                        }
                    }
                    boolean more = list.size() > PAGE_SIZE;
                    if (more) list.removeLast();
                    return new Page(
                            List.copyOf(list),
                            more,
                            pref(c, viewer, false).accepts,
                            list.isEmpty() ? 0 : list.getFirst().id);
                });
    }

    CompletableFuture<Letter> open(UUID actor, long id) {
        return db.transaction(
                c -> {
                    Letter item = get(c, actor, id);
                    if (item != null && item.unread)
                        try (var q =
                                c.prepareStatement(
                                        "INSERT IGNORE INTO"
                                                + " post_receipt(player_uuid,letter_id,filed)"
                                                + " VALUES(?,?,FALSE)")) {
                            q.setBytes(1, uuidBytes(actor));
                            q.setLong(2, id);
                            q.executeUpdate();
                        }
                    return item;
                });
    }

    CompletableFuture<Response> file(UUID actor, long id, boolean archive) {
        return db.transaction(
                c -> {
                    if (get(c, actor, id) == null) return error("找不到这封信");
                    try (var q =
                            c.prepareStatement(
                                    "INSERT INTO post_receipt(player_uuid,letter_id,filed)"
                                            + " VALUES(?,?,?) ON DUPLICATE KEY UPDATE"
                                            + " filed=VALUES(filed)")) {
                        q.setBytes(1, uuidBytes(actor));
                        q.setLong(2, id);
                        q.setBoolean(3, archive);
                        q.executeUpdate();
                    }
                    return new Response(true, archive ? "已移至个人归档" : "已恢复到原信箱");
                });
    }

    CompletableFuture<Response> readAll(UUID actor, long through) {
        return db.transaction(
                c -> {
                    int count;
                    try (var q =
                            c.prepareStatement(
                                    "INSERT IGNORE INTO post_receipt(player_uuid,letter_id,filed)"
                                        + " SELECT ?,l.letter_id,FALSE FROM post_letter l WHERE "
                                            + INBOX
                                            + " AND l.letter_id<=?")) {
                        q.setBytes(1, uuidBytes(actor));
                        q.setBytes(2, uuidBytes(actor));
                        q.setLong(3, through);
                        count = q.executeUpdate();
                    }
                    return new Response(true, "已将 " + count + " 封信标为已读，新到邮件仍保留未读标记");
                });
    }

    CompletableFuture<Response> accept(UUID actor, boolean enabled) {
        return db.transaction(
                c -> {
                    if (ProfileService.correspondent(c, actor, null, true) == null)
                        return error("账户不可用");
                    try (var q =
                            c.prepareStatement(
                                    "INSERT INTO post_preference(player_uuid,accept_letters)"
                                            + " VALUES(?,?) ON DUPLICATE KEY UPDATE"
                                            + " accept_letters=VALUES(accept_letters)")) {
                        q.setBytes(1, uuidBytes(actor));
                        q.setBoolean(2, enabled);
                        q.executeUpdate();
                    }
                    return new Response(true, enabled ? "已接收玩家来信" : "已拒收新的玩家来信，系统通知仍会送达");
                });
    }

    CompletableFuture<Member> address(String name) {
        return db.transaction(c -> ProfileService.correspondent(c, null, name, false));
    }

    CompletableFuture<Member> reply(UUID viewer, long id) {
        return db.transaction(
                c -> {
                    var l = get(c, viewer, id);
                    return l == null || l.mine || !"letter".equals(l.kind)
                            ? null
                            : ProfileService.correspondent(c, l.sender, null, false);
                });
    }

    static boolean valid(String title, String text) {
        return ProfileService.printable(title, 32)
                && ProfileService.printable(text, 140)
                && !title.contains("|")
                && !text.contains("|");
    }

    CompletableFuture<Response> deliver(UUID actor, boolean admin, Draft draft) {
        if (!actor.equals(draft.sender)
                || !valid(draft.subject, draft.body)
                || draft.broadcast && (!admin || draft.target != null)
                || !draft.broadcast && draft.target == null)
            return CompletableFuture.completedFuture(error("请核对身份、收件人和信件内容"));
        return db.transaction(
                c -> {
                    Member recipient = null;
                    if (!draft.broadcast) {
                        recipient =
                                ProfileService.lockCorrespondents(c, actor, draft.target.name());
                        if (recipient == null || !recipient.id().equals(draft.target.id()))
                            return error("收件人无效、已改名或是你本人");
                        if (!pref(c, recipient.id(), true).accepts) return error("对方已关闭玩家来信");
                    }
                    Member sender = ProfileService.correspondent(c, actor, null, true);
                    if (sender == null || (!draft.broadcast && ProfileService.muted(c, actor)))
                        return error("此账户暂不能寄信");
                    var key = "mail:" + draft.token;
                    try (var q =
                            c.prepareStatement(
                                    "SELECT 1 FROM post_letter WHERE source_key=? FOR UPDATE")) {
                        q.setString(1, key);
                        try (var r = q.executeQuery()) {
                            if (r.next()) return error("该信件已寄出");
                        }
                    }
                    if (!draft.broadcast) {
                        long now = ChronicleService.time(c);
                        var options = pref(c, actor, true);
                        if (now - options.last < 20) return error("每 20 秒可寄一封信，请稍后再试");
                        try (var q =
                                c.prepareStatement(
                                        "INSERT INTO post_preference(player_uuid,last_sent)"
                                                + " VALUES(?,?) ON DUPLICATE KEY UPDATE"
                                                + " last_sent=VALUES(last_sent)")) {
                            q.setBytes(1, uuidBytes(actor));
                            q.setLong(2, now);
                            q.executeUpdate();
                        }
                    }
                    PostOffice.insert(
                            c,
                            key,
                            draft.broadcast ? "admin" : "letter",
                            draft.broadcast ? null : actor,
                            draft.broadcast ? "管理组 · " + sender.name() : sender.name(),
                            recipient == null ? null : recipient.id(),
                            recipient == null ? "" : recipient.name(),
                            draft.subject,
                            draft.body,
                            "");
                    return new Response(
                            true,
                            draft.broadcast
                                    ? "全服公告已发至每位玩家的收件箱"
                                    : "已寄给 " + recipient.name() + "，对方离线也能收到");
                });
    }

    private record Reference(String table, String column) {}

    private static final List<Reference> REFERENCES =
            List.of(
                    new Reference("post_preference", "player_uuid"),
                            new Reference("post_receipt", "player_uuid"),
                    new Reference("post_letter", "sender_uuid"),
                            new Reference("post_letter", "receiver_uuid"));

    public static boolean hasIdentity(Connection c, UUID player) throws SQLException {
        for (var ref : REFERENCES)
            try (var q =
                    c.prepareStatement(
                            "SELECT 1 FROM "
                                    + ref.table
                                    + " WHERE "
                                    + ref.column
                                    + "=? LIMIT 1 FOR UPDATE")) {
                q.setBytes(1, uuidBytes(player));
                try (var r = q.executeQuery()) {
                    if (r.next()) return true;
                }
            }
        return false;
    }

    public static void moveIdentity(Connection c, UUID from, UUID to) throws SQLException {
        for (var ref : REFERENCES)
            try (var q =
                    c.prepareStatement(
                            "UPDATE "
                                    + ref.table
                                    + " SET "
                                    + ref.column
                                    + "=? WHERE "
                                    + ref.column
                                    + "=?")) {
                q.setBytes(1, uuidBytes(to));
                q.setBytes(2, uuidBytes(from));
                q.executeUpdate();
            }
    }

    public void joined(UUID id) {
        reminders.joined(id);
    }

    public void forget(UUID id) {
        reminders.forget(id);
    }

    public void tick(MinecraftServer server) {
        reminders.tick(server, db);
    }
}
