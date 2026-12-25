package cn.contribution.landmark;

import static cn.contribution.account.AccountService.bytesUuid;
import static cn.contribution.account.AccountService.uuidBytes;
import static cn.contribution.landmark.Landmark.*;

import cn.contribution.config.ServerConfig;
import cn.contribution.database.DatabaseService;

import java.sql.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** Shared H2/MySQL directory. Only explicit player actions access this data. */
public final class LandmarkService {
    private final DatabaseService db;
    final String server;

    public LandmarkService(DatabaseService db, ServerConfig config) {
        this.db = db;
        this.server = config.serverId;
    }

    CompletableFuture<Page> list(Player viewer, Query filter, int page) {
        if (page < 1 || page > 1000000) throw new IllegalArgumentException("页码超出范围。");
        return db.transaction(
                c -> {
                    StringBuilder sql =
                            new StringBuilder(
                                    "SELECT"
                                        + " l.landmark_id,l.name,l.facility_type,l.visit_status,l.server_id,l.dimension_id,l.block_x,l.block_y,l.block_z,l.archived"
                                        + " FROM landmark l WHERE ");
                    var args = new ArrayList<Object>();
                    boolean archived = filter.scope().equals("已归档");
                    sql.append(archived ? "l.archived>0" : "l.archived=0");
                    if (archived && !viewer.admin()) {
                        sql.append(" AND (l.archived=1 OR l.owner_uuid=?)");
                        args.add(uuidBytes(viewer.id()));
                    }
                    if (filter.scope().equals("我能编辑") && !viewer.admin()) {
                        sql.append(
                                " AND (l.owner_uuid=? OR EXISTS (SELECT 1 FROM landmark_editor e"
                                    + " WHERE e.landmark_id=l.landmark_id AND e.player_uuid=?))");
                        args.add(uuidBytes(viewer.id()));
                        args.add(uuidBytes(viewer.id()));
                    }
                    if (!filter.server().isEmpty()) {
                        sql.append(" AND l.server_id=?");
                        args.add(filter.server());
                    }
                    if (!filter.type().equals("全部")) {
                        sql.append(" AND l.facility_type=?");
                        args.add(filter.type());
                    }
                    if (!filter.access().equals("全部")) {
                        sql.append(" AND l.visit_status=?");
                        args.add(filter.access());
                    }
                    if (!filter.keyword().isEmpty()) {
                        String pattern =
                                "%"
                                        + filter.keyword()
                                                .toLowerCase(Locale.ROOT)
                                                .replace("!", "!!")
                                                .replace("%", "!%")
                                                .replace("_", "!_")
                                        + "%";
                        sql.append(
                                " AND (LOWER(l.name) LIKE ? ESCAPE '!' OR LOWER(l.builders) LIKE ?"
                                        + " ESCAPE '!' OR LOWER(l.designers) LIKE ? ESCAPE '!')");
                        args.add(pattern);
                        args.add(pattern);
                        args.add(pattern);
                    }
                    sql.append(" ORDER BY l.updated_at DESC,l.landmark_id DESC LIMIT ? OFFSET ?");
                    args.add(PAGE_SIZE + 1);
                    args.add((page - 1) * PAGE_SIZE);
                    var cards = new ArrayList<Card>();
                    try (var q = c.prepareStatement(sql.toString())) {
                        int n = 1;
                        for (Object arg : args) q.setObject(n++, arg);
                        try (var r = q.executeQuery()) {
                            while (r.next()) {
                                if (cards.size() == PAGE_SIZE)
                                    return new Page(List.copyOf(cards), true);
                                cards.add(
                                        new Card(
                                                r.getLong("landmark_id"),
                                                r.getString("name"),
                                                r.getString("facility_type"),
                                                r.getString("visit_status"),
                                                point(r),
                                                r.getInt("archived")));
                            }
                        }
                    }
                    return new Page(List.copyOf(cards), false);
                });
    }

    CompletableFuture<Optional<Landmark>> view(Player viewer, long id) {
        return db.transaction(
                c -> {
                    Landmark item = load(c, id);
                    return item != null && item.visible(viewer)
                            ? Optional.of(item)
                            : Optional.empty();
                });
    }

    private static Point point(ResultSet r) throws SQLException {
        return new Point(
                r.getString("server_id"),
                r.getString("dimension_id"),
                r.getInt("block_x"),
                r.getInt("block_y"),
                r.getInt("block_z"));
    }

    static Landmark load(Connection c, long id) throws SQLException {
        try (var q =
                c.prepareStatement(
                        "SELECT l.*,o.player_name AS owner_name,u.player_name AS editor_name FROM"
                                + " landmark l JOIN contribution_account o ON"
                                + " o.player_uuid=l.owner_uuid JOIN contribution_account u ON"
                                + " u.player_uuid=l.last_editor_uuid WHERE l.landmark_id=?")) {
            q.setLong(1, id);
            try (var r = q.executeQuery()) {
                if (!r.next()) return null;
                var details =
                        new Details(
                                r.getString("name"),
                                r.getString("facility_type"),
                                r.getString("visit_status"),
                                point(r),
                                r.getLong("completed_at"),
                                r.getString("builders"),
                                r.getString("designers"),
                                r.getString("introduction"),
                                r.getString("instructions"));
                var editors = new LinkedHashMap<UUID, String>();
                try (var a =
                        c.prepareStatement(
                                "SELECT e.player_uuid,p.player_name FROM landmark_editor e JOIN"
                                    + " contribution_account p ON p.player_uuid=e.player_uuid WHERE"
                                    + " e.landmark_id=? ORDER BY p.player_name_normalized")) {
                    a.setLong(1, id);
                    try (var rows = a.executeQuery()) {
                        while (rows.next())
                            editors.put(bytesUuid(rows.getBytes(1)), rows.getString(2));
                    }
                }
                return new Landmark(
                        id,
                        r.getLong("revision"),
                        bytesUuid(r.getBytes("owner_uuid")),
                        r.getString("owner_name"),
                        r.getString("editor_name"),
                        r.getInt("archived"),
                        r.getLong("created_at"),
                        r.getLong("updated_at"),
                        details,
                        Collections.unmodifiableMap(editors));
            }
        }
    }

    /** Lock identities before landmark writes, in the same order as UUID maintenance. */
    static Map<String, UUID> accounts(Connection c, UUID actor, List<String> editors)
            throws SQLException {
        String extra =
                editors.isEmpty()
                        ? ""
                        : " OR player_name_normalized IN ("
                                + String.join(",", Collections.nCopies(editors.size(), "?"))
                                + ")";
        var names = new HashMap<String, UUID>();
        try (var q =
                c.prepareStatement(
                        "SELECT player_uuid,player_name_normalized FROM contribution_account WHERE"
                                + " player_uuid=?"
                                + extra
                                + " ORDER BY player_uuid FOR UPDATE")) {
            q.setBytes(1, uuidBytes(actor));
            int i = 2;
            for (String name : editors) q.setString(i++, name.toLowerCase(Locale.ROOT));
            try (var r = q.executeQuery()) {
                while (r.next()) names.put(r.getString(2), bytesUuid(r.getBytes(1)));
            }
        }
        return names;
    }

    static boolean lock(Connection c, long id, long revision) throws SQLException {
        try (var q =
                c.prepareStatement(
                        "SELECT revision FROM landmark WHERE landmark_id=? FOR UPDATE")) {
            q.setLong(1, id);
            try (var r = q.executeQuery()) {
                return r.next() && r.getLong(1) == revision;
            }
        }
    }

    private static Receipt fail(long id, String message) {
        return new Receipt(id, false, message);
    }

    private static Receipt stale(long id) {
        return fail(id, "记录已变更，请重新查看后再编辑。");
    }

    CompletableFuture<Receipt> save(
            Player viewer, UUID token, long id, long revision, Details next, String permissions) {
        Objects.requireNonNull(next);
        Objects.requireNonNull(token);
        var editors = Landmark.collaborators(permissions);
        return db.transaction(
                        c -> {
                            var accounts = accounts(c, viewer.id(), editors);
                            if (!accounts.containsValue(viewer.id())) return fail(id, "账户尚未就绪。");
                            if (id == 0) {
                                try (var q =
                                        c.prepareStatement(
                                                "SELECT owner_uuid,landmark_id FROM landmark WHERE"
                                                        + " creation_token=?")) {
                                    q.setBytes(1, uuidBytes(token));
                                    try (var r = q.executeQuery()) {
                                        if (r.next())
                                            return bytesUuid(r.getBytes(1)).equals(viewer.id())
                                                    ? new Receipt(r.getLong(2), true, "该设施已创建。")
                                                    : fail(0, "创建凭据无效。");
                                    }
                                }
                                if (!server.equals(next.point().server()) || revision != 0)
                                    return fail(0, "新记录应使用当前服务器。");
                            } else if (!lock(c, id, revision)) return stale(id);

                            Landmark old = id == 0 ? null : load(c, id);
                            if (id != 0 && (old == null || !old.edit(viewer)))
                                return fail(id, "该设施不可编辑。");
                            if (old != null
                                    && changesRealm(old.data().point(), next.point())
                                    && watchEnabled(c, id))
                                return fail(id, "请先关闭原位置的监控，再跨服或跨维度移动设施。");
                            UUID owner = old == null ? viewer.id() : old.owner();
                            Set<UUID> members = new LinkedHashSet<>();
                            for (String name : editors) {
                                UUID uuid = accounts.get(name.toLowerCase(Locale.ROOT));
                                if (uuid == null)
                                    return fail(id, "未找到共同编辑人 " + name + "，请确认其已在本群组服建立账户。");
                                if (!uuid.equals(owner)) members.add(uuid);
                            }
                            if (old != null && !old.manage(viewer)) {
                                if (!old.data().builders().equals(next.builders())
                                        || !old.data().designers().equals(next.designers())
                                        || !old.collaborators().keySet().equals(members))
                                    return fail(id, "只有创建者和管理员可以更改署名或共同编辑人。");
                            }
                            long now = Instant.now().getEpochSecond();
                            long saved =
                                    old == null
                                            ? insert(c, viewer.id(), token, now, next)
                                            : update(c, viewer.id(), revision, id, now, next);
                            if (old == null || !old.data().name().equals(next.name()))
                                MaterialIndex.refresh(c, saved);
                            boolean review =
                                    old != null
                                            && !old.data().point().equals(next.point())
                                            && invalidatePlaces(c, saved);
                            if (old == null || !old.collaborators().keySet().equals(members)) {
                                if (old != null)
                                    try (var q =
                                            c.prepareStatement(
                                                    "DELETE FROM landmark_editor WHERE"
                                                            + " landmark_id=?")) {
                                        q.setLong(1, id);
                                        q.executeUpdate();
                                    }
                                if (!members.isEmpty())
                                    try (var q =
                                            c.prepareStatement(
                                                    "INSERT INTO"
                                                        + " landmark_editor(landmark_id,player_uuid)"
                                                        + " VALUES(?,?)")) {
                                        for (UUID member : members) {
                                            q.setLong(1, saved);
                                            q.setBytes(2, uuidBytes(member));
                                            q.addBatch();
                                        }
                                        q.executeBatch();
                                    }
                            }
                            return new Receipt(
                                    saved,
                                    true,
                                    old == null
                                            ? "设施已发布。"
                                            : review
                                                    ? "设施位置已更新。请在手册的「位置」中核对并保存各点位，核对前暂停复制。"
                                                    : "设施已更新。");
                        })
                .thenApply(LandmarkService::refresh);
    }

    // Lock order is landmark then manual, as in FacilityManualService.save. Preserve the
    // previous coordinates for review even when a machine moves within the same dimension.
    private static boolean invalidatePlaces(Connection c, long id) throws SQLException {
        try (var q =
                c.prepareStatement(
                        """
                        UPDATE facility_manual SET place_review=TRUE, checked_at=0, revision=revision+1
                        WHERE landmark_id=? AND place_server<>''
                        """)) {
            q.setLong(1, id);
            return q.executeUpdate() == 1;
        }
    }

    private static int bind(PreparedStatement q, UUID actor, long now, Details data)
            throws SQLException {
        int index = 1;
        q.setBytes(index++, uuidBytes(actor));
        q.setLong(index++, now);
        q.setString(index++, data.name());
        q.setString(index++, data.type());
        q.setString(index++, data.access());
        q.setString(index++, data.point().server());
        q.setString(index++, data.point().dimension());
        q.setInt(index++, data.point().x());
        q.setInt(index++, data.point().y());
        q.setInt(index++, data.point().z());
        q.setLong(index++, data.completion());
        q.setString(index++, data.builders());
        q.setString(index++, data.designers());
        q.setString(index++, data.introduction());
        q.setString(index++, data.instructions());
        return index;
    }

    private static long insert(Connection c, UUID owner, UUID token, long now, Details data)
            throws SQLException {
        String sql =
                "INSERT INTO"
                    + " landmark(last_editor_uuid,updated_at,name,facility_type,visit_status,server_id,dimension_id,block_x,block_y,block_z,completed_at,builders,designers,introduction,instructions,owner_uuid,created_at,creation_token,revision)"
                    + " VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,1)";
        try (var q = c.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            int index = bind(q, owner, now, data);
            q.setBytes(index++, uuidBytes(owner));
            q.setLong(index++, now);
            q.setBytes(index, uuidBytes(token));
            q.executeUpdate();
            try (var r = q.getGeneratedKeys()) {
                if (!r.next()) throw new SQLException("Missing generated landmark ID");
                return r.getLong(1);
            }
        }
    }

    private static long update(
            Connection c, UUID actor, long revision, long id, long now, Details data)
            throws SQLException {
        String sql =
                "UPDATE landmark SET"
                    + " last_editor_uuid=?,updated_at=?,name=?,facility_type=?,visit_status=?,server_id=?,dimension_id=?,block_x=?,block_y=?,block_z=?,completed_at=?,builders=?,designers=?,introduction=?,instructions=?,revision=revision+1"
                    + " WHERE landmark_id=? AND revision=? AND archived=0";
        try (var q = c.prepareStatement(sql)) {
            int index = bind(q, actor, now, data);
            q.setLong(index++, id);
            q.setLong(index, revision);
            if (q.executeUpdate() != 1) throw new SQLException("Landmark changed while saving");
            return id;
        }
    }

    private static boolean changesRealm(Point before, Point after) {
        return !before.server().equals(after.server())
                || !before.dimension().equals(after.dimension());
    }

    private static boolean watchEnabled(Connection c, long id) throws SQLException {
        try (var q =
                c.prepareStatement(
                        "SELECT 1 FROM facility_watch WHERE landmark_id=? AND enabled=1 FOR"
                                + " UPDATE")) {
            q.setLong(1, id);
            try (var r = q.executeQuery()) {
                return r.next();
            }
        }
    }

    /** Invalidate the local observer only after the database commit has completed. */
    private static Receipt refresh(Receipt result) {
        if (result.ok()) FacilityMonitor.changed();
        return result;
    }

    CompletableFuture<Receipt> archive(Player viewer, long id, long revision, boolean restore) {
        return transition(viewer, id, revision, restore ? Action.RESTORE : Action.ARCHIVE);
    }

    CompletableFuture<Receipt> seal(Player viewer, long id, long revision) {
        return transition(viewer, id, revision, Action.SEAL);
    }

    CompletableFuture<Receipt> delete(Player viewer, long id, long revision) {
        return transition(viewer, id, revision, Action.DELETE);
    }

    private enum Action {
        RESTORE,
        ARCHIVE,
        SEAL,
        DELETE
    }

    private CompletableFuture<Receipt> transition(
            Player viewer, long id, long revision, Action action) {
        return db.transaction(
                        c -> {
                            if (!accounts(c, viewer.id(), List.of()).containsValue(viewer.id()))
                                return fail(id, "账户尚未就绪。");
                            if (!lock(c, id, revision)) return stale(id);
                            Landmark old = load(c, id);
                            if (old == null || !old.canArchive(viewer))
                                return fail(id, "没有权限或状态已经变化。");
                            if (action == Action.DELETE) return remove(c, id, revision);
                            int state =
                                    switch (action) {
                                        case ARCHIVE -> old.archived() == 0 ? 1 : -1;
                                        case RESTORE -> old.archived() != 0 ? 0 : -1;
                                        case SEAL -> viewer.admin() && old.archived() != 2 ? 2 : -1;
                                        default -> -1;
                                    };
                            if (state < 0) return fail(id, "没有权限或状态已经变化。");
                            try (var q =
                                    c.prepareStatement(
                                            "UPDATE landmark SET"
                                                + " archived=?,updated_at=?,last_editor_uuid=?,revision=revision+1"
                                                + " WHERE landmark_id=? AND revision=?")) {
                                q.setInt(1, state);
                                q.setLong(2, Instant.now().getEpochSecond());
                                q.setBytes(3, uuidBytes(viewer.id()));
                                q.setLong(4, id);
                                q.setLong(5, revision);
                                if (q.executeUpdate() != 1)
                                    throw new SQLException("Facility changed while archiving");
                            }
                            FacilityWatchStore.transition(
                                    c, id, viewer.id(), action == Action.RESTORE);
                            return new Receipt(
                                    id,
                                    true,
                                    switch (state) {
                                        case 0 -> "设施已还原至主目录。";
                                        case 1 -> "已归档，可在设施历史中查看。";
                                        default -> "管理员已封存该设施。";
                                    });
                        })
                .thenApply(LandmarkService::refresh);
    }

    private static Receipt remove(Connection c, long id, long revision) throws SQLException {
        // Preserve historical text, participants and issued tickets. Invalidate outstanding
        // chronicle edit confirmations before removing the corresponding facility.
        try (var q =
                c.prepareStatement(
                        "UPDATE community_event SET landmark_id=0,revision=revision+1 WHERE"
                                + " landmark_id=?")) {
            q.setLong(1, id);
            q.executeUpdate();
        }
        try (var q = c.prepareStatement("DELETE FROM landmark_editor WHERE landmark_id=?")) {
            q.setLong(1, id);
            q.executeUpdate();
        }
        try (var q =
                c.prepareStatement("DELETE FROM landmark WHERE landmark_id=? AND revision=?")) {
            q.setLong(1, id);
            q.setLong(2, revision);
            if (q.executeUpdate() != 1) throw new SQLException("Facility changed while deleting");
        }
        return new Receipt(0, true, "设施及附属记录已删除。大事记正文、署名和纪念票仍保留。");
    }

    public static boolean hasIdentity(Connection c, UUID id) throws SQLException {
        for (String query :
                List.of(
                        "SELECT 1 FROM landmark WHERE owner_uuid=? LIMIT 1 FOR UPDATE",
                        "SELECT 1 FROM landmark WHERE last_editor_uuid=? LIMIT 1 FOR UPDATE",
                        "SELECT 1 FROM landmark_editor WHERE player_uuid=? LIMIT 1 FOR UPDATE")) {
            try (var q = c.prepareStatement(query)) {
                q.setBytes(1, uuidBytes(id));
                try (var r = q.executeQuery()) {
                    if (r.next()) return true;
                }
            }
        }
        return false;
    }

    /** Caller holds both account locks and has verified that the destination has no records. */
    public static void moveIdentity(Connection c, UUID source, UUID target) throws SQLException {
        byte[] previous = uuidBytes(source);
        try (var q =
                c.prepareStatement(
                        "UPDATE landmark SET revision=revision+1 WHERE owner_uuid=? OR"
                                + " last_editor_uuid=? OR landmark_id IN (SELECT landmark_id FROM"
                                + " landmark_editor WHERE player_uuid=?)")) {
            for (int i = 1; i <= 3; i++) q.setBytes(i, previous);
            q.executeUpdate();
        }
        for (String sql :
                List.of(
                        "UPDATE landmark SET owner_uuid=? WHERE owner_uuid=?",
                        "UPDATE landmark SET last_editor_uuid=? WHERE last_editor_uuid=?",
                        "UPDATE landmark_editor SET player_uuid=? WHERE player_uuid=?")) {
            try (var q = c.prepareStatement(sql)) {
                q.setBytes(1, uuidBytes(target));
                q.setBytes(2, previous);
                q.executeUpdate();
            }
        }
    }
}
