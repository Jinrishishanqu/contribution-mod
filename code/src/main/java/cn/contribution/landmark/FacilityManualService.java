package cn.contribution.landmark;

import static cn.contribution.account.AccountService.bytesUuid;
import static cn.contribution.account.AccountService.uuidBytes;
import static cn.contribution.landmark.FacilityManual.*;
import static cn.contribution.landmark.Landmark.*;

import cn.contribution.chronicle.ChronicleService;
import cn.contribution.config.ServerConfig;
import cn.contribution.database.DatabaseService;

import java.sql.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** Facility knowledge is player-authored. Searches never inspect containers or load chunks. */
public final class FacilityManualService {
    private final DatabaseService db;
    final String server;

    public FacilityManualService(DatabaseService db, ServerConfig config) {
        this.db = db;
        server = config.serverId;
    }

    private static Landmark visible(Connection c, Player viewer, long id) throws SQLException {
        Landmark item = LandmarkService.load(c, id);
        return item != null && item.visible(viewer) ? item : null;
    }

    /** Serialize writes against permission changes, archive/restore, and concurrent edits. */
    private static Landmark lock(Connection c, Player viewer, Landmark expected)
            throws SQLException {
        if (!LandmarkService.accounts(c, viewer.id(), List.of()).containsValue(viewer.id())
                || !LandmarkService.lock(c, expected.id(), expected.revision())) return null;
        var item = LandmarkService.load(c, expected.id());
        return item != null && item.archived() == 0 ? item : null;
    }

    private static Receipt unavailable(long id) {
        return new Receipt(id, false, "设施已变更或不可操作，请重新打开。");
    }

    CompletableFuture<Optional<FacilityManual>> manual(Player viewer, long id) {
        return db.transaction(
                c -> {
                    var item = visible(c, viewer, id);
                    if (item == null) return Optional.empty();
                    try (var q =
                            c.prepareStatement(
                                    "SELECT m.*,p.player_name FROM facility_manual m JOIN"
                                        + " contribution_account p ON p.player_uuid=m.editor_uuid"
                                        + " WHERE m.landmark_id=?")) {
                        q.setLong(1, id);
                        try (var r = q.executeQuery()) {
                            if (!r.next())
                                return Optional.of(
                                        new FacilityManual(item, 0, "", 0, "", "", Map.of()));
                            var fields = new HashMap<String, String>();
                            fields.put("checked_at", r.getString("checked_at"));
                            fields.put(
                                    "place_review", Boolean.toString(r.getBoolean("place_review")));
                            for (var chapter : Chapter.values())
                                for (var field : chapter.fields)
                                    fields.put(field.key(), r.getString(field.key()));
                            return Optional.of(
                                    new FacilityManual(
                                            item,
                                            r.getLong("revision"),
                                            r.getString("player_name"),
                                            r.getLong("updated_at"),
                                            r.getString("place_server"),
                                            r.getString("place_dimension"),
                                            Map.copyOf(fields)));
                        }
                    }
                });
    }

    CompletableFuture<Receipt> save(
            Player viewer, FacilityManual expected, Chapter chapter, List<String> raw) {
        return save(viewer, expected, chapter, raw, false);
    }

    CompletableFuture<Receipt> save(
            Player viewer,
            FacilityManual expected,
            Chapter chapter,
            List<String> raw,
            boolean confirmed) {
        var values = validate(chapter, raw);
        long id = expected.item().id();
        return db.transaction(
                c -> {
                    var item = lock(c, viewer, expected.item());
                    if (item == null || !item.edit(viewer)) return unavailable(id);
                    long rev = 0;
                    try (var q =
                            c.prepareStatement(
                                    "SELECT revision FROM facility_manual WHERE landmark_id=? FOR"
                                            + " UPDATE")) {
                        q.setLong(1, id);
                        try (var r = q.executeQuery()) {
                            if (r.next()) rev = r.getLong(1);
                        }
                    }
                    if (rev != expected.revision())
                        return new Receipt(id, false, "手册已有新版本，请刷新后再编辑。");

                    // Only enum constants can supply column names. Blank values clear a chapter.
                    List<String> cols =
                            new ArrayList<>(List.of("editor_uuid", "updated_at", "revision"));
                    for (var f : chapter.fields) cols.add(f.key());
                    boolean locations = chapter == Chapter.PLACES;
                    boolean reset =
                            locations || chapter == Chapter.GOODS || chapter == Chapter.STORAGE;
                    if (reset) cols.add("checked_at");
                    if (locations)
                        cols.addAll(List.of("place_server", "place_dimension", "place_review"));
                    if (confirmed && chapter == Chapter.STORAGE && expected.moved())
                        return new Receipt(id, false, "请先核对手册中的位置并保存，再核实仓储。");
                    String sql =
                            rev == 0
                                    ? "INSERT INTO facility_manual("
                                            + String.join(",", cols)
                                            + ",landmark_id) VALUES ("
                                            + "?,".repeat(cols.size())
                                            + "?)"
                                    : "UPDATE facility_manual SET "
                                            + String.join("=?,", cols)
                                            + "=? WHERE landmark_id=?";
                    try (var q = c.prepareStatement(sql)) {
                        q.setBytes(1, uuidBytes(viewer.id()));
                        long updated = ChronicleService.time(c);
                        q.setLong(2, updated);
                        q.setLong(3, rev + 1);
                        int i = 4;
                        for (String value : values) q.setString(i++, value);
                        if (reset)
                            q.setLong(i++, confirmed && chapter == Chapter.STORAGE ? updated : 0);
                        if (locations) {
                            boolean clear = values.stream().allMatch(String::isEmpty);
                            q.setString(i++, clear ? "" : item.data().point().server());
                            q.setString(i++, clear ? "" : item.data().point().dimension());
                            q.setBoolean(i++, false);
                        }
                        q.setLong(i, id);
                        if (q.executeUpdate() != 1)
                            throw new SQLException("Facility manual not updated");
                    }
                    if (chapter == Chapter.GOODS || chapter == Chapter.STORAGE)
                        MaterialIndex.refresh(c, id);
                    return new Receipt(id, true, chapter.label + "已更新。");
                });
    }

    private static int offset(int page) {
        if (page < 1 || page > 1000000) throw new IllegalArgumentException("页码超出范围。");
        return (page - 1) * PAGE_SIZE;
    }

    CompletableFuture<Matches> lookup(String keyword, int page) {
        String word = text("产物", keyword, 40);
        if (word.isBlank()) throw new IllegalArgumentException("请输入产物名称。");
        int start = offset(page);
        return db.transaction(
                c -> {
                    var items = MaterialNavigation.search(c, word, false, start, PAGE_SIZE + 1);
                    return new Matches(
                            word,
                            List.copyOf(items.subList(0, Math.min(items.size(), PAGE_SIZE))),
                            items.size() > PAGE_SIZE);
                });
    }

    CompletableFuture<Optional<Notes>> notes(Player viewer, long id, int page) {
        int start = offset(page);
        return db.transaction(
                c -> {
                    Landmark item = visible(c, viewer, id);
                    if (item == null) return Optional.empty();
                    var entries = new ArrayList<Note>();
                    try (var q =
                            c.prepareStatement(
                                    "SELECT"
                                        + " n.note_id,n.author_uuid,p.player_name,n.posted_at,n.message"
                                        + " FROM facility_note n JOIN contribution_account p ON"
                                        + " n.author_uuid=p.player_uuid WHERE n.landmark_id=? ORDER"
                                        + " BY n.note_id DESC LIMIT ? OFFSET ?")) {
                        q.setLong(1, id);
                        q.setInt(2, PAGE_SIZE + 1);
                        q.setInt(3, start);
                        try (var r = q.executeQuery()) {
                            while (r.next()) {
                                if (entries.size() == PAGE_SIZE)
                                    return Optional.of(new Notes(item, List.copyOf(entries), true));
                                entries.add(
                                        new Note(
                                                r.getLong(1),
                                                bytesUuid(r.getBytes(2)),
                                                r.getString(3),
                                                r.getLong(4),
                                                r.getString(5)));
                            }
                        }
                    }
                    return Optional.of(new Notes(item, List.copyOf(entries), false));
                });
    }

    CompletableFuture<Receipt> add(Player author, Landmark expected, String raw) {
        String message = noteText(raw);
        long id = expected.id();
        return db.transaction(
                c -> {
                    if (lock(c, author, expected) == null) return unavailable(id);
                    long now = ChronicleService.time(c);
                    try (var q =
                            c.prepareStatement(
                                    "SELECT posted_at FROM facility_note WHERE author_uuid=? ORDER"
                                            + " BY posted_at DESC LIMIT 1")) {
                        q.setBytes(1, uuidBytes(author.id()));
                        try (var r = q.executeQuery()) {
                            if (r.next() && now - r.getLong(1) < 30)
                                return new Receipt(id, false, "每 30 秒可写一条设施记录，换服也会保留冷却。");
                        }
                    }
                    try (var q =
                            c.prepareStatement(
                                    "INSERT INTO"
                                        + " facility_note(landmark_id,author_uuid,posted_at,message)"
                                        + " VALUES (?,?,?,?)")) {
                        q.setLong(1, id);
                        q.setBytes(2, uuidBytes(author.id()));
                        q.setLong(3, now);
                        q.setString(4, message);
                        q.executeUpdate();
                    }
                    return new Receipt(id, true, "记录已公开。");
                });
    }

    CompletableFuture<Receipt> withdraw(Player viewer, Landmark expected, long note) {
        long id = expected.id();
        return db.transaction(
                c -> {
                    var item = lock(c, viewer, expected);
                    if (item == null) return unavailable(id);
                    boolean manager = item.manage(viewer);
                    // Retain the signature and posting time for cooldowns and chronology.
                    try (var q =
                            c.prepareStatement(
                                    "UPDATE facility_note SET message='' WHERE landmark_id=? AND"
                                            + " note_id=? AND message<>''"
                                            + (manager ? "" : " AND author_uuid=?"))) {
                        q.setLong(1, id);
                        q.setLong(2, note);
                        if (!manager) q.setBytes(3, uuidBytes(viewer.id()));
                        if (q.executeUpdate() != 1)
                            return new Receipt(id, false, "记录不存在、已撤回或没有撤回权限。");
                    }
                    return new Receipt(id, true, "已撤回正文，保留作者和时间。");
                });
    }

    public static boolean hasIdentity(Connection c, UUID id) throws SQLException {
        for (String sql :
                List.of(
                        "SELECT 1 FROM facility_manual WHERE editor_uuid=? LIMIT 1 FOR UPDATE",
                        "SELECT 1 FROM facility_note WHERE author_uuid=? LIMIT 1 FOR UPDATE")) {
            try (var q = c.prepareStatement(sql)) {
                q.setBytes(1, uuidBytes(id));
                try (var r = q.executeQuery()) {
                    if (r.next()) return true;
                }
            }
        }
        return false;
    }

    public static void moveIdentity(Connection c, UUID source, UUID target) throws SQLException {
        for (String sql :
                List.of(
                        "UPDATE facility_manual SET editor_uuid=?,revision=revision+1 WHERE"
                                + " editor_uuid=?",
                        "UPDATE facility_note SET author_uuid=? WHERE author_uuid=?")) {
            try (var q = c.prepareStatement(sql)) {
                q.setBytes(1, uuidBytes(target));
                q.setBytes(2, uuidBytes(source));
                q.executeUpdate();
            }
        }
    }
}
