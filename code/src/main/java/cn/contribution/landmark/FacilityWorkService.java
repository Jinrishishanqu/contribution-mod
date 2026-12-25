package cn.contribution.landmark;

import static cn.contribution.account.AccountService.bytesUuid;
import static cn.contribution.account.AccountService.uuidBytes;
import static cn.contribution.landmark.Landmark.*;

import cn.contribution.account.AccountIdentityService;
import cn.contribution.chronicle.ChronicleService;
import cn.contribution.config.ServerConfig;
import cn.contribution.database.DatabaseService;

import net.minecraft.server.MinecraftServer;

import java.sql.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** Reports, automatic public notices and personal feedback are committed together. */
public final class FacilityWorkService {
    private final DatabaseService db;
    private final FacilityWorkDelivery delivery;
    static final int LENGTH = 120;
    private static final int PAGE = 5;

    public FacilityWorkService(DatabaseService db, ServerConfig config) {
        this.db = db;
        this.delivery = new FacilityWorkDelivery(db);
    }

    public void tick(MinecraftServer server) {
        delivery.tick(server);
    }

    public void joined() {
        delivery.joined();
    }

    enum ListKind {
        TODO,
        REPORTED,
        REPAIRS
    }

    record Sheet<T>(List<T> rows, boolean next, Landmark facility) {}

    record Bulletin(
            long number,
            long repair,
            String facility,
            String kind,
            UUID author,
            String name,
            String text,
            long posted) {
        boolean canRemove(Player p) {
            return kind.equals("POST") && (p.admin() || p.id().equals(author));
        }
    }

    record Ticket(
            long number,
            long facility,
            String name,
            long revision,
            boolean active,
            String issue,
            String reporter,
            UUID assignee,
            String technician,
            long opened,
            long closed,
            UUID reporterId,
            boolean reporterClosed) {
        boolean canFinish(Player p) {
            return active && closed == 0 && (p.id().equals(assignee) || p.id().equals(reporterId));
        }
    }

    private static final String BOARD =
            "SELECT"
                + " b.bulletin_id,b.repair_id,l.name,b.bulletin_kind,b.actor_uuid,a.player_name,b.message,b.posted_at"
                + " FROM facility_bulletin b JOIN contribution_account a ON"
                + " a.player_uuid=b.actor_uuid LEFT JOIN landmark l ON l.landmark_id=b.landmark_id"
                + " WHERE b.message IS NOT NULL AND (b.landmark_id IS NULL OR l.archived=0)";
    private static final String TICKETS =
            "SELECT"
                + " t.repair_id,t.landmark_id,l.name,l.revision,l.archived,t.issue,r.player_name,t.assignee_uuid,a.player_name,t.opened_at,t.closed_at,t.reporter_uuid,t.reporter_closed"
                + " FROM facility_repair t JOIN landmark l ON t.landmark_id=l.landmark_id JOIN"
                + " contribution_account r ON r.player_uuid=t.reporter_uuid JOIN"
                + " contribution_account a ON a.player_uuid=t.assignee_uuid WHERE ";

    private static Bulletin bulletin(ResultSet r) throws SQLException {
        return new Bulletin(
                r.getLong(1),
                r.getLong(2),
                r.getString(3),
                r.getString(4),
                bytesUuid(r.getBytes(5)),
                r.getString(6),
                r.getString(7),
                r.getLong(8));
    }

    private static Ticket ticket(ResultSet r) throws SQLException {
        return new Ticket(
                r.getLong(1),
                r.getLong(2),
                r.getString(3),
                r.getLong(4),
                r.getInt(5) == 0,
                r.getString(6),
                r.getString(7),
                bytesUuid(r.getBytes(8)),
                r.getString(9),
                r.getLong(10),
                r.getLong(11),
                bytesUuid(r.getBytes(12)),
                r.getBoolean(13));
    }

    private static int offset(int page) {
        if (page < 1 || page > 100000) throw new IllegalArgumentException("页码超出范围。");
        return (page - 1) * PAGE;
    }

    CompletableFuture<Sheet<Bulletin>> board(int page) {
        int offset = offset(page);
        return db.transaction(
                c -> {
                    try (var q =
                            c.prepareStatement(
                                    BOARD + " ORDER BY b.bulletin_id DESC LIMIT ? OFFSET ?")) {
                        q.setInt(1, PAGE + 1);
                        q.setInt(2, offset);
                        try (var r = q.executeQuery()) {
                            var rows = new ArrayList<Bulletin>();
                            while (rows.size() < PAGE && r.next()) rows.add(bulletin(r));
                            return new Sheet<>(
                                    List.copyOf(rows), rows.size() == PAGE && r.next(), null);
                        }
                    }
                });
    }

    CompletableFuture<Bulletin> bulletin(long id) {
        return db.transaction(
                c -> {
                    try (var q = c.prepareStatement(BOARD + " AND b.bulletin_id=?")) {
                        q.setLong(1, id);
                        try (var r = q.executeQuery()) {
                            return r.next() ? bulletin(r) : null;
                        }
                    }
                });
    }

    CompletableFuture<Sheet<Ticket>> tickets(Player actor, ListKind kind, long facility, int page) {
        int offset = offset(page);
        return db.transaction(
                c -> {
                    Landmark item =
                            kind == ListKind.REPAIRS ? LandmarkService.load(c, facility) : null;
                    if (kind == ListKind.REPAIRS && (item == null || !item.visible(actor)))
                        return null;
                    String filter =
                            switch (kind) {
                                case TODO ->
                                        "t.assignee_uuid=? AND t.closed_at IS NULL AND"
                                                + " l.archived=0";
                                case REPORTED -> "t.reporter_uuid=? AND l.archived<>2";
                                case REPAIRS -> "t.landmark_id=?";
                            };
                    try (var q =
                            c.prepareStatement(
                                    TICKETS
                                            + filter
                                            + " ORDER BY t.repair_id DESC LIMIT ? OFFSET ?")) {
                        if (kind == ListKind.REPAIRS) q.setLong(1, facility);
                        else q.setBytes(1, uuidBytes(actor.id()));
                        q.setInt(2, PAGE + 1);
                        q.setInt(3, offset);
                        try (var r = q.executeQuery()) {
                            var rows = new ArrayList<Ticket>();
                            while (rows.size() < PAGE && r.next()) rows.add(ticket(r));
                            return new Sheet<>(
                                    List.copyOf(rows), rows.size() == PAGE && r.next(), item);
                        }
                    }
                });
    }

    CompletableFuture<Ticket> ticket(Player actor, long number) {
        return db.transaction(
                c -> {
                    try (var q =
                            c.prepareStatement(
                                    TICKETS
                                            + "t.repair_id=? AND (l.archived<>2 OR l.owner_uuid=?"
                                            + " OR ?=1)")) {
                        q.setLong(1, number);
                        q.setBytes(2, uuidBytes(actor.id()));
                        q.setInt(3, actor.admin() ? 1 : 0);
                        try (var r = q.executeQuery()) {
                            return r.next() ? ticket(r) : null;
                        }
                    }
                });
    }

    private static Receipt fail(String message) {
        return new Receipt(0, false, message);
    }

    private static String content(String value) {
        String clean = Landmark.text("正文", value, LENGTH);
        if (clean.isBlank()) throw new IllegalArgumentException("请填写正文。");
        return clean;
    }

    private static boolean active(Connection c, long id, long revision) throws SQLException {
        try (var q =
                c.prepareStatement(
                        "SELECT revision,archived FROM landmark WHERE landmark_id=? FOR UPDATE")) {
            q.setLong(1, id);
            try (var r = q.executeQuery()) {
                return r.next() && r.getLong(1) == revision && r.getInt(2) == 0;
            }
        }
    }

    /** Account locks serialize each author's cooldown across nodes, including post withdrawal. */
    private static boolean cooling(Connection c, UUID author, String kind, long since)
            throws SQLException {
        try (var q =
                c.prepareStatement(
                        "SELECT 1 FROM facility_bulletin WHERE actor_uuid=? AND bulletin_kind=? AND"
                                + " posted_at>? LIMIT 1")) {
            q.setBytes(1, uuidBytes(author));
            q.setString(2, kind);
            q.setLong(3, since);
            try (var r = q.executeQuery()) {
                return r.next();
            }
        }
    }

    private static boolean human(Map<String, UUID> users, UUID actor) {
        return users.entrySet().stream()
                .anyMatch(
                        row ->
                                row.getValue().equals(actor)
                                        && !AccountIdentityService.isBotName(row.getKey()));
    }

    private static long write(
            Connection c,
            UUID actor,
            String kind,
            long facility,
            long repair,
            String message,
            long when)
            throws SQLException {
        try (var q =
                c.prepareStatement(
                        "INSERT INTO facility_bulletin"
                            + " (landmark_id,repair_id,actor_uuid,bulletin_kind,message,posted_at)"
                            + " VALUES(?,?,?,?,?,?)",
                        Statement.RETURN_GENERATED_KEYS)) {
            if (facility == 0) q.setNull(1, Types.BIGINT);
            else q.setLong(1, facility);
            if (repair == 0) q.setNull(2, Types.BIGINT);
            else q.setLong(2, repair);
            q.setBytes(3, uuidBytes(actor));
            q.setString(4, kind);
            q.setString(5, message);
            q.setLong(6, when);
            return insert(q);
        }
    }

    private static long insert(PreparedStatement q) throws SQLException {
        q.executeUpdate();
        try (var keys = q.getGeneratedKeys()) {
            if (!keys.next()) throw new SQLException("No facility work identifier");
            return keys.getLong(1);
        }
    }

    CompletableFuture<Receipt> post(UUID actor, String message) {
        String clean = content(message);
        return db.transaction(
                c -> {
                    if (!human(LandmarkService.accounts(c, actor, List.of()), actor))
                        return fail("玩家账户尚未就绪。");
                    long now = ChronicleService.time(c);
                    if (cooling(c, actor, "POST", now - 60)) return fail("每分钟可以发布一条公告。");
                    long id = write(c, actor, "POST", 0, 0, clean, now);
                    return new Receipt(id, true, "已在全服设施公告栏发布。");
                });
    }

    CompletableFuture<Receipt> withdraw(Player actor, long number) {
        return db.transaction(
                c -> {
                    if (!human(LandmarkService.accounts(c, actor.id(), List.of()), actor.id()))
                        return fail("玩家账户尚未就绪。");
                    try (var q =
                            c.prepareStatement(
                                    "UPDATE facility_bulletin SET message=NULL WHERE bulletin_id=?"
                                        + " AND message IS NOT NULL AND bulletin_kind='POST' AND"
                                        + " (actor_uuid=? OR ?=1)")) {
                        q.setLong(1, number);
                        q.setBytes(2, uuidBytes(actor.id()));
                        q.setInt(3, actor.admin() ? 1 : 0);
                        return q.executeUpdate() == 1
                                ? new Receipt(number, true, "公告已撤下。")
                                : fail("公告不存在或不可撤下。");
                    }
                });
    }

    CompletableFuture<Receipt> report(
            UUID actor, long facility, long revision, String player, String issue) {
        String name = player.strip().replaceFirst("^@", "").toLowerCase(Locale.ROOT);
        if (!name.matches("[a-z0-9_]{1,16}") || AccountIdentityService.isBotName(name))
            throw new IllegalArgumentException("请填写一位已有账户的玩家名，例如 @Steve。");
        String clean = content(issue);
        return db.transaction(
                c -> {
                    var accounts = LandmarkService.accounts(c, actor, List.of(name));
                    if (!human(accounts, actor)) return fail("玩家账户尚未就绪。");
                    UUID assigned = accounts.get(name);
                    if (assigned == null) return fail("找不到被提及的玩家，请核对完整游戏名。");
                    if (!active(c, facility, revision)) return fail("设施已变更或不可报修，请刷新后重试。");
                    long now = ChronicleService.time(c);
                    if (cooling(c, actor, "OPEN", now - 30)) return fail("每 30 秒可报修一次。");
                    long number;
                    try (var q =
                            c.prepareStatement(
                                    "INSERT INTO facility_repair"
                                        + " (landmark_id,reporter_uuid,assignee_uuid,issue,opened_at,notify_uuid)"
                                        + " VALUES(?,?,?,?,?,?)",
                                    Statement.RETURN_GENERATED_KEYS)) {
                        q.setLong(1, facility);
                        q.setBytes(2, uuidBytes(actor));
                        q.setBytes(3, uuidBytes(assigned));
                        q.setString(4, clean);
                        q.setLong(5, now);
                        q.setBytes(6, uuidBytes(assigned));
                        number = insert(q);
                    }
                    write(c, actor, "OPEN", facility, number, clean, now);
                    cn.contribution.mail.PostOffice.send(
                            c,
                            assigned,
                            "repair:open:" + number,
                            "facility",
                            "新的维修待办 #" + number,
                            "设施 #" + facility + " 有人报修并指定你处理，详情和最新状态见报修单。",
                            "facility ticket " + number);
                    return new Receipt(
                            number, true, "报修单 #" + number + " 已交给 @" + name + "，并发布全服公告。");
                });
    }

    CompletableFuture<Receipt> complete(UUID actor, long facility, long revision, long number) {
        return db.transaction(
                c -> {
                    if (!human(LandmarkService.accounts(c, actor, List.of()), actor))
                        return fail("玩家账户尚未就绪。");
                    if (!active(c, facility, revision)) return fail("设施已变更或只读，请重新查看。");
                    long now = ChronicleService.time(c);
                    try (var select =
                            c.prepareStatement(
                                    "SELECT issue,reporter_uuid,assignee_uuid FROM facility_repair"
                                        + " WHERE repair_id=? AND landmark_id=? AND closed_at IS"
                                        + " NULL FOR UPDATE")) {
                        select.setLong(1, number);
                        select.setLong(2, facility);
                        try (var r = select.executeQuery()) {
                            if (!r.next()) return fail("待办已结束或不存在。");
                            UUID reporter = bytesUuid(r.getBytes(2)),
                                    assignee = bytesUuid(r.getBytes(3));
                            if (!actor.equals(assignee) && !actor.equals(reporter))
                                return fail("仅维修人和申报人可以确认已恢复。");
                            boolean self = !actor.equals(assignee);
                            UUID notify = self ? assignee : reporter;
                            try (var q =
                                    c.prepareStatement(
                                            "UPDATE facility_repair SET closed_at=?,"
                                                    + " notify_uuid=?,reporter_closed=? WHERE"
                                                    + " repair_id=? AND closed_at IS NULL")) {
                                q.setLong(1, now);
                                q.setBytes(2, uuidBytes(notify));
                                q.setBoolean(3, self);
                                q.setLong(4, number);
                                if (q.executeUpdate() != 1) return fail("待办已结束。");
                            }
                            write(c, actor, "DONE", facility, number, r.getString(1), now);
                            cn.contribution.mail.PostOffice.send(
                                    c,
                                    notify,
                                    "repair:done:" + number,
                                    "facility",
                                    "报修单 #" + number + " 已修好",
                                    "设施 #"
                                            + facility
                                            + (self ? " 的申报人已确认恢复，无需再处理。" : " 的指定维修人已标记完成。"),
                                    "facility ticket " + number);
                            return new Receipt(
                                    number,
                                    true,
                                    self ? "已确认恢复，已通知维修人并发布公告。" : "已完成维修，系统会通知申报人，公告已发布。");
                        }
                    }
                });
    }

    private record Identity(String table, String column) {}

    private static final List<Identity> LINKS =
            List.of(
                    new Identity("facility_repair", "reporter_uuid"),
                            new Identity("facility_repair", "assignee_uuid"),
                    new Identity("facility_repair", "notify_uuid"),
                            new Identity("facility_bulletin", "actor_uuid"));

    public static boolean hasIdentity(Connection c, UUID id) throws SQLException {
        for (var link : LINKS) {
            try (var q =
                    c.prepareStatement(
                            "SELECT 1 FROM "
                                    + link.table()
                                    + " WHERE "
                                    + link.column()
                                    + "=? LIMIT 1")) {
                q.setBytes(1, uuidBytes(id));
                try (var rows = q.executeQuery()) {
                    if (rows.next()) return true;
                }
            }
        }
        return false;
    }

    public static void moveIdentity(Connection c, UUID source, UUID target) throws SQLException {
        for (var link : LINKS) {
            try (var q =
                    c.prepareStatement(
                            "UPDATE "
                                    + link.table()
                                    + " SET "
                                    + link.column()
                                    + "=? WHERE "
                                    + link.column()
                                    + "=?")) {
                q.setBytes(1, uuidBytes(target));
                q.setBytes(2, uuidBytes(source));
                q.executeUpdate();
            }
        }
    }
}
