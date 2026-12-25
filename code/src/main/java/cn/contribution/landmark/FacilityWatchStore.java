package cn.contribution.landmark;

import static cn.contribution.account.AccountService.uuidBytes;
import static cn.contribution.landmark.Landmark.*;

import cn.contribution.database.DatabaseService;

import java.sql.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;

final class FacilityWatchStore {
    static final int PAGE = 6;
    static final int RETAIN = 8192;
    private final DatabaseService db;

    FacilityWatchStore(DatabaseService db) {
        this.db = db;
    }

    record Box(Point min, Point max) {
        Box {
            if (!min.server().equals(max.server()) || !min.dimension().equals(max.dimension()))
                throw new IllegalArgumentException("两个角必须在同一服和维度");
            int x = max.x() - min.x() + 1, y = max.y() - min.y() + 1, z = max.z() - min.z() + 1;
            if (x < 1 || x > 16 || y < 1 || y > 16 || z < 1 || z > 16 || x * y * z > 256)
                throw new IllegalArgumentException("含边界在内，每边 1 至 16 格，总体积最多 256 格");
        }

        int volume() {
            return (max.x() - min.x() + 1) * (max.y() - min.y() + 1) * (max.z() - min.z() + 1);
        }

        String coords() {
            return min.position() + (min.equals(max) ? "" : " 至 " + max.position());
        }

        static Box parse(Point p, String input) {
            String[] f = input.strip().split("[ ,，|\\s]+");
            if (f.length != 6) throw new IllegalArgumentException("请填写两个角的 XYZ 整数坐标，单格可填两次相同的坐标");
            try {
                int[] a = Arrays.stream(f).mapToInt(Integer::parseInt).toArray();
                return new Box(
                        new Point(
                                p.server(),
                                p.dimension(),
                                Math.min(a[0], a[3]),
                                Math.min(a[1], a[4]),
                                Math.min(a[2], a[5])),
                        new Point(
                                p.server(),
                                p.dimension(),
                                Math.max(a[0], a[3]),
                                Math.max(a[1], a[4]),
                                Math.max(a[2], a[5])));
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("坐标须为整数");
            }
        }
    }

    record Region(long id, long revision, boolean enabled, Box box) {
        @Override
        public int hashCode() {
            return Long.hashCode(id * 31 + revision);
        }

        String label() {
            return enabled ? box.min().realm() + " · " + box.coords() : "未启用";
        }
    }

    record Row(
            long id,
            long revision,
            long ms,
            String kind,
            String name,
            String where,
            String before,
            String after) {}

    record View(Landmark item, Region region, List<Row> rows, boolean more) {}

    private static Region read(ResultSet r) throws SQLException {
        String node = r.getString("server_id"), dim = r.getString("dimension_id");
        return new Region(
                r.getLong("landmark_id"),
                r.getLong("revision"),
                r.getInt("enabled") == 1,
                new Box(
                        new Point(
                                node, dim, r.getInt("min_x"), r.getInt("min_y"), r.getInt("min_z")),
                        new Point(
                                node,
                                dim,
                                r.getInt("max_x"),
                                r.getInt("max_y"),
                                r.getInt("max_z"))));
    }

    private static Region region(Connection c, long id) throws SQLException {
        try (var q = c.prepareStatement("SELECT * FROM facility_watch WHERE landmark_id=?")) {
            q.setLong(1, id);
            try (var r = q.executeQuery()) {
                return r.next() ? read(r) : null;
            }
        }
    }

    static List<Region> active(Connection c, String node) throws SQLException {
        try (var q =
                c.prepareStatement(
                        "SELECT w.* FROM facility_watch w JOIN landmark l ON"
                            + " l.landmark_id=w.landmark_id WHERE w.enabled=1 AND w.server_id=? AND"
                            + " l.server_id=w.server_id AND l.dimension_id=w.dimension_id AND"
                            + " l.archived=0 ORDER BY w.landmark_id")) {
            q.setString(1, node);
            var result = new ArrayList<Region>();
            try (var r = q.executeQuery()) {
                while (r.next()) result.add(read(r));
            }
            return List.copyOf(result);
        }
    }

    CompletableFuture<View> view(Player actor, long id, String category, int page, long detail) {
        return db.transaction(
                c -> {
                    Landmark l = LandmarkService.load(c, id);
                    if (l == null || !l.visible(actor)) return null;
                    var rows = new ArrayList<Row>();
                    try (var q =
                            c.prepareStatement(
                                    "SELECT * FROM facility_watch_log WHERE landmark_id=?"
                                            + (detail > 0
                                                    ? " AND event_id=?"
                                                    : category.equals("all")
                                                            ? ""
                                                            : " AND category=?")
                                            + " ORDER BY happened_ms DESC,event_id DESC LIMIT 7"
                                            + " OFFSET ?")) {
                        int i = 1;
                        q.setLong(i++, id);
                        if (detail > 0) q.setLong(i++, detail);
                        else if (!category.equals("all")) q.setString(i++, category);
                        q.setLong(i, detail > 0 ? 0L : (page - 1L) * PAGE);
                        try (var r = q.executeQuery()) {
                            while (r.next())
                                rows.add(
                                        new Row(
                                                r.getLong("event_id"),
                                                r.getLong("watch_rev"),
                                                r.getLong("happened_ms"),
                                                r.getString("category"),
                                                r.getString("actor_name"),
                                                r.getString("location_text"),
                                                r.getString("old_state"),
                                                r.getString("new_state")));
                        }
                    }
                    return new View(
                            l,
                            region(c, id),
                            List.copyOf(rows.subList(0, Math.min(rows.size(), PAGE))),
                            rows.size() > PAGE);
                });
    }

    private static String name(Connection c, UUID actor) throws SQLException {
        try (var q =
                c.prepareStatement(
                        "SELECT player_name FROM contribution_account WHERE player_uuid=?")) {
            q.setBytes(1, uuidBytes(actor));
            try (var r = q.executeQuery()) {
                return r.next() ? r.getString(1) : actor.toString();
            }
        }
    }

    private static final String INSERT =
            "INSERT INTO"
                + " facility_watch_log(landmark_id,watch_rev,happened_ms,category,actor_name,location_text,old_state,new_state,batch_id,entry_index)"
                + " VALUES(?,?,?,?,?,?,?,?,?,?) ON DUPLICATE KEY UPDATE"
                + " entry_index=VALUES(entry_index)";

    private static void bind(PreparedStatement q, long id, Row row, byte[] key, int seq)
            throws SQLException {
        q.setLong(1, id);
        q.setLong(2, row.revision);
        q.setLong(3, row.ms);
        q.setString(4, row.kind);
        q.setString(5, row.name);
        q.setString(6, row.where);
        q.setString(7, row.before);
        q.setString(8, row.after);
        q.setBytes(9, key);
        q.setInt(10, seq);
    }

    private static void config(
            Connection c,
            long id,
            long revision,
            long ms,
            UUID actor,
            String label,
            String old,
            String next)
            throws SQLException {
        try (var q = c.prepareStatement(INSERT)) {
            bind(
                    q,
                    id,
                    new Row(0, revision, ms, "area", name(c, actor), label, old, next),
                    uuidBytes(UUID.randomUUID()),
                    0);
            q.executeUpdate();
        }
    }

    static void transition(Connection c, long id, UUID actor, boolean restore) throws SQLException {
        var old = region(c, id);
        if (old == null || !old.enabled) return;
        long ms = System.currentTimeMillis();
        try (var q =
                c.prepareStatement(
                        "UPDATE facility_watch SET revision=revision+1,changed_ms=? WHERE"
                                + " landmark_id=?")) {
            q.setLong(1, ms);
            q.setLong(2, id);
            q.executeUpdate();
        }
        config(
                c,
                id,
                old.revision + 1,
                ms,
                actor,
                restore ? "恢复监控" : "暂停监控",
                restore ? "暂停" : old.label(),
                restore ? old.label() : "暂停");
    }

    CompletableFuture<Receipt> change(
            Player actor, long id, long base, long revision, String input) {
        return db.transaction(
                        c -> {
                            if (!LandmarkService.lock(c, id, base))
                                return new Receipt(id, false, "设施已改动，请刷新");
                            var l = LandmarkService.load(c, id);
                            if (l == null || !l.edit(actor))
                                return new Receipt(id, false, "仅开放设施的编辑人可设置监控");
                            Region old = region(c, id);
                            if ((old == null ? 0 : old.revision) != revision)
                                return new Receipt(id, false, "监控区域已变化，请重新查看");
                            boolean enabled = input != null;
                            if (!enabled && (old == null || !old.enabled))
                                return new Receipt(id, false, "监控已关闭");
                            Box next;
                            try {
                                next = enabled ? Box.parse(l.data().point(), input) : old.box;
                            } catch (IllegalArgumentException e) {
                                return new Receipt(id, false, e.getMessage());
                            }
                            if (enabled && old != null && old.enabled && old.box.equals(next))
                                return new Receipt(id, false, "监控区域没有变化");
                            var area = new Region(id, revision + 1, enabled, next);
                            long now = System.currentTimeMillis();
                            try (var q =
                                    c.prepareStatement(
                                            "INSERT INTO"
                                                + " facility_watch(landmark_id,revision,enabled,server_id,dimension_id,min_x,min_y,min_z,max_x,max_y,max_z,changed_ms)"
                                                + " VALUES(?,?,?,?,?,?,?,?,?,?,?,?) ON DUPLICATE"
                                                + " KEY UPDATE"
                                                + " revision=VALUES(revision),enabled=VALUES(enabled),server_id=VALUES(server_id),dimension_id=VALUES(dimension_id),min_x=VALUES(min_x),min_y=VALUES(min_y),min_z=VALUES(min_z),max_x=VALUES(max_x),max_y=VALUES(max_y),max_z=VALUES(max_z),changed_ms=VALUES(changed_ms)")) {
                                q.setLong(1, id);
                                q.setLong(2, area.revision);
                                q.setInt(3, enabled ? 1 : 0);
                                q.setString(4, next.min.server());
                                q.setString(5, next.min.dimension());
                                q.setInt(6, next.min.x());
                                q.setInt(7, next.min.y());
                                q.setInt(8, next.min.z());
                                q.setInt(9, next.max.x());
                                q.setInt(10, next.max.y());
                                q.setInt(11, next.max.z());
                                q.setLong(12, now);
                                q.executeUpdate();
                            }
                            config(
                                    c,
                                    id,
                                    area.revision,
                                    now,
                                    actor.id(),
                                    enabled ? "设置区域" : "关闭监控",
                                    old == null ? "未启用" : old.label(),
                                    area.label());
                            return new Receipt(
                                    id,
                                    true,
                                    enabled
                                            ? "已保存 " + next.volume() + " 格，所在服加载后开始监控"
                                            : "已关闭监控，保留历史");
                        })
                .thenApply(
                        result -> {
                            if (result.ok()) FacilityMonitor.changed();
                            return result;
                        });
    }

    // One ordered writer per node. Only sampled categories rotate. Region edits remain permanent.
    private final Map<Long, Integer> counts = new HashMap<>();

    private void trim(Connection c, long id, String kind, int n) throws SQLException {
        long key = id * 2 + (kind.equals("player") ? 1 : 0);
        if (counts.merge(key, n, Integer::sum) < 256) return;
        counts.remove(key);
        try (var q =
                c.prepareStatement(
                        "SELECT happened_ms,event_id FROM facility_watch_log WHERE landmark_id=?"
                                + " AND category=? ORDER BY happened_ms DESC,event_id DESC LIMIT 1"
                                + " OFFSET "
                                + RETAIN)) {
            q.setLong(1, id);
            q.setString(2, kind);
            try (var r = q.executeQuery()) {
                if (!r.next()) return;
                try (var remove =
                        c.prepareStatement(
                                "DELETE FROM facility_watch_log WHERE landmark_id=? AND category=?"
                                    + " AND (happened_ms<? OR (happened_ms=? AND event_id<=?))")) {
                    remove.setLong(1, id);
                    remove.setString(2, kind);
                    remove.setLong(3, r.getLong(1));
                    remove.setLong(4, r.getLong(1));
                    remove.setLong(5, r.getLong(2));
                    remove.executeUpdate();
                }
            }
        }
    }

    // A late batch may straddle a region change or archive. Validate the old window under the
    // same lock as edits, so stale snapshots can never recreate a deleted row or extend a window.
    private static long cutoff(Connection c, Region area) throws SQLException {
        try (var q =
                c.prepareStatement(
                        "SELECT landmark_id FROM landmark WHERE landmark_id=? FOR UPDATE")) {
            q.setLong(1, area.id);
            try (var r = q.executeQuery()) {
                if (!r.next()) return 0;
            }
        }
        try (var q =
                c.prepareStatement(
                        "SELECT revision,enabled FROM facility_watch WHERE landmark_id=? FOR"
                                + " UPDATE")) {
            q.setLong(1, area.id);
            try (var r = q.executeQuery()) {
                if (!r.next()) return 0;
                if (r.getLong(1) == area.revision) return r.getInt(2) == 1 ? Long.MAX_VALUE : 0;
            }
        }
        try (var q =
                c.prepareStatement(
                        "SELECT happened_ms FROM facility_watch_log WHERE landmark_id=? AND"
                                + " category='area' AND watch_rev=?")) {
            q.setLong(1, area.id);
            q.setLong(2, area.revision + 1);
            try (var r = q.executeQuery()) {
                return r.next() ? r.getLong(1) : 0;
            }
        }
    }

    CompletableFuture<Void> append(FacilityMonitor.Batch batch) {
        return db.transaction(
                c -> {
                    var groups = new LinkedHashMap<Region, List<FacilityMonitor.Sample>>();
                    for (var sample : batch.samples())
                        groups.computeIfAbsent(sample.area(), k -> new ArrayList<>()).add(sample);
                    var ordered = new ArrayList<>(groups.keySet());
                    ordered.sort(
                            Comparator.comparingLong(Region::id)
                                    .thenComparingLong(Region::revision));
                    try (var q = c.prepareStatement(INSERT)) {
                        int seq = 0;
                        for (var area : ordered) {
                            long cutoff = cutoff(c, area);
                            int player = 0, auto = 0;
                            for (var sample : groups.get(area)) {
                                int index = seq++;
                                if (sample.ms() >= cutoff) continue;
                                var row = sample.row();
                                bind(q, area.id, row, batch.key(), index);
                                q.addBatch();
                                if (row.kind.equals("player")) player++;
                                else auto++;
                            }
                            if (player + auto > 0) {
                                q.executeBatch();
                                q.clearBatch();
                            }
                            if (player > 0) trim(c, area.id, "player", player);
                            if (auto > 0) trim(c, area.id, "auto", auto);
                        }
                    }
                    return null;
                });
    }
}
