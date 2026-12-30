package cn.contribution.landmark;

import static cn.contribution.landmark.Landmark.*;

import cn.contribution.account.AccountService;
import cn.contribution.config.ServerConfig;
import cn.contribution.database.DatabaseService;
import cn.contribution.database.DatabaseState;
import cn.contribution.ui.DialogStyle;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.serialization.JsonOps;

import io.netty.buffer.Unpooled;

import net.minecraft.SharedConstants;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.dialog.Dialog;
import net.minecraft.server.dialog.MultiActionDialog;
import net.minecraft.server.dialog.action.CommandTemplate;
import net.minecraft.server.permissions.PermissionSet;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

public final class LandmarkChecks {
    private static final Point LOCATION =
            new Point("survival", "minecraft:the_nether", -23, 103, 17);
    private static final Player owner = player(false),
            editor = player(false),
            second = player(false),
            visitor = player(false),
            admin = player(true),
            moved = player(false);

    private static Player player(boolean admin) {
        return new Player(UUID.randomUUID(), admin);
    }

    public static void main(String[] args) throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var lookup =
                net.minecraft.data.registries.VanillaRegistries.createReloadableLookup(
                        net.minecraft.data.registries.VanillaRegistries.createWorldLookup());
        net.minecraft.core.registries.BuiltInRegistries.DATA_COMPONENT_INITIALIZERS
                .build(lookup)
                .forEach(
                        net.minecraft.core.component.DataComponentInitializers.PendingComponents
                                ::apply);
        commands();
        var data = dialogs();
        ServerConfig cfg = new ServerConfig();
        cfg.database.mode = "embedded";
        cfg.databaseThreads = 3;
        var path =
                Files.createTempDirectory(Path.of("build"), "landmarks-").resolve("contribution");
        long id;
        try (var db = new DatabaseService(cfg, path)) {
            check(db.start().join() == DatabaseState.AVAILABLE, "landmark migration");
            var accounts = new AccountService(db, cfg.serverId);
            int i = 0;
            for (var p : List.of(owner, editor, second, visitor, admin, moved))
                accounts.registerPlayer(
                                p.id(),
                                List.of("Owner", "EditOne", "EditTwo", "Visitor", "Admin", "Moved")
                                        .get(i++))
                        .join();
            id = shared(db, cfg, data);
            checkHistoryAndDeletion(db, cfg, data);
        }
        try (var db = new DatabaseService(cfg, path)) {
            check(db.start().join() == DatabaseState.AVAILABLE, "reopen");
            check(
                    new LandmarkService(db, cfg)
                            .view(visitor, id)
                            .join()
                            .orElseThrow()
                            .creator()
                            .equals("Moved"),
                    "reopened owner");
        }
        System.out.println("LANDMARKS_PASS");
    }

    private static void commands() {
        var dispatcher = new CommandDispatcher<CommandSourceStack>();
        LandmarkCommands.register(dispatcher);
        var source =
                new CommandSourceStack(
                        CommandSource.NULL,
                        Vec3.ZERO,
                        Vec2.ZERO,
                        null,
                        PermissionSet.NO_PERMISSIONS,
                        Component.literal("test"),
                        null);
        for (String root : List.of("landmark", "facility"))
            for (String suffix :
                    List.of(
                            "",
                            " new",
                            " filter",
                            " help",
                            " search 红石 机器",
                            " page 3",
                            " edit 9",
                            " view 4",
                            " archive 7",
                            " restore 7",
                            " find filter||other|全部|全部|全部|.",
                            " form " + UUID.randomUUID() + " credits|建造者|甲,乙|Staff|.",
                            " confirm " + UUID.randomUUID(),
                            " page 0",
                            " edit 0")) {
                var p = dispatcher.parse(root + suffix, source);
                check(
                        (!p.getReader().canRead() && p.getContext().getCommand() != null)
                                == !suffix.endsWith(" 0"),
                        "syntax " + suffix);
            }
        for (String command :
                List.of(
                        "facility history",
                        "facility lookup",
                        "facility board",
                        "facility todo",
                        "facility manual 4",
                        "facility notes 4",
                        "facility monitor 4",
                        "facility repairs 4",
                        "facility delete 4",
                        "facility seal 4",
                        "landmark delete 4")) {
            var p = dispatcher.parse(command, source);
            boolean permitted = command.startsWith("facility") && !command.contains("seal");
            check(
                    (!p.getReader().canRead() && p.getContext().getCommand() != null) == permitted,
                    "facility permission " + command);
        }
    }

    private static Details dialogs() {
        for (String name : List.of("主基地（养老）传送站", "0123456789".repeat(4))) {
            var point = new Point("survival", "minecraft:overworld", 1314, 77, -2617);
            var card = new Card(1, name, "交通", "开放", point, 0);
            var directory =
                    (MultiActionDialog)
                            LandmarkDialogs.board(new Page(List.of(card), false), Query.ALL, 1);
            var row = directory.actions().getFirst();
            var button = row.button();
            String title = "#1\u00a0\u00a0" + name + " · 交通 · 开放";
            String place = "survival · 主世界 · XYZ 1314 77 -2617";
            check(
                    directory.columns() == 1
                            && button.width() == DialogStyle.WIDTH
                            && DialogStyle.role(row) == DialogStyle.Role.RECORD
                            && button.label().getString().equals(title)
                            && button.tooltip()
                                    .orElseThrow()
                                    .getString()
                                    .equals(title + "\n" + place)
                            && DialogStyle.recordDetail(button)
                                    .orElseThrow()
                                    .getString()
                                    .equals(place),
                    "full facility title and coordinates");
            check(wire(directory).contains(name), "facility name on wire");
        }
        var draft = new LandmarkDraft("Owner", LOCATION);
        var token = UUID.randomUUID();
        String first = wire(LandmarkDialogs.form(draft, token, 1, null));
        check(
                first.contains("下界")
                        && first.contains("-23")
                        && Math.abs(Instant.now().getEpochSecond() - draft.completion) < 30,
                "creation defaults");
        var basics = (MultiActionDialog) LandmarkDialogs.form(draft, token, 1, null);
        var command = (CommandTemplate) basics.actions().getFirst().action().orElseThrow();
        String instantiated =
                command.template()
                        .instantiate(
                                Map.of(
                                        "name",
                                        "一号机 100%_",
                                        "kind",
                                        "机器",
                                        "visit",
                                        "请先联系",
                                        "x",
                                        "-23",
                                        "y",
                                        "103",
                                        "z",
                                        "17",
                                        "when",
                                        "2024-02-29 01:30"));
        String fields = instantiated.substring(instantiated.indexOf("base|"));
        draft.next(fields.replace("base|", "here|"), LOCATION);
        check(date(draft.completion).equals("2024-02-29 01:30"), "relocate keeps edited date");
        draft.next(fields, LOCATION);
        wire(LandmarkDialogs.form(draft, token, 1, null));
        draft.next("notes|一号主机|等停机灯熄灭再关机|.", LOCATION);
        wire(LandmarkDialogs.form(draft, token, 1, null));
        draft.next("credits|设计甲，建设乙、设计甲|外部作者 A,作者乙|EditOne,EditTwo|.", LOCATION);
        String result = wire(LandmarkDialogs.form(draft, token, 1, null));
        check(
                result.contains("facility confirm")
                        && result.contains("2024-02-29 01:30")
                        && draft.builders.equals("设计甲,建设乙"),
                "confirmation");
        check(LandmarkDraft.filter("filter|||全部|全部|全部|.").equals(Query.ALL), "empty filter");
        wire(LandmarkDialogs.filter(Query.ALL, 1));
        wire(LandmarkDialogs.message("成功", 7, 1));
        reject(() -> Landmark.parseDate("2023-02-29 12:59"));
        reject(() -> Landmark.text("name", "hello\n/world", 40));
        reject(() -> Landmark.text("name", "§4admin", 40));
        reject(() -> Landmark.names("a,b,c,d,e", true));
        reject(() -> Landmark.names("a,b,恶意", true));
        reject(() -> LandmarkDraft.fields("credits|a|b|c|d|.", 3));
        return draft.details();
    }

    private static long shared(DatabaseService db, ServerConfig cfg, Details data) {
        var main = new LandmarkService(db, cfg);
        var otherConfig = new ServerConfig();
        otherConfig.mainServer = false;
        otherConfig.serverId = "other";
        var other = new LandmarkService(db, otherConfig);
        var token = UUID.randomUUID();
        var first = main.save(owner, token, 0, 0, data, "EditOne,EditTwo");
        var replay = main.save(owner, token, 0, 0, data, "EditOne,EditTwo");
        CompletableFuture.allOf(first, replay).join();
        long id = first.join().id();
        check(
                id > 0
                        && id == replay.join().id()
                        && other.list(visitor, Query.ALL, 1).join().cards().size() == 1,
                "creation replay");
        var record = other.view(visitor, id).join().orElseThrow();
        check(
                record.edit(owner)
                        && record.edit(editor)
                        && record.edit(second)
                        && !record.edit(visitor),
                "editor access");
        var editScreen = wire(LandmarkDialogs.detail(record, editor, 1));
        check(
                editScreen.contains("facility edit")
                        && !editScreen.contains("facility archive")
                        && !wire(LandmarkDialogs.detail(record, visitor, 1))
                                .contains("facility edit"),
                "permission-aware details");
        check(
                !other.save(visitor, UUID.randomUUID(), id, 1, data, "EditOne,EditTwo").join().ok(),
                "unauthorized update");
        check(
                !other.save(editor, UUID.randomUUID(), id, 1, data, "EditOne").join().ok(),
                "no collaborator takeover");
        check(
                !other.save(owner, UUID.randomUUID(), id, 1, data, "unknown").join().ok(),
                "unknown account");
        var forged =
                new Details(
                        data.name(),
                        data.type(),
                        data.access(),
                        LOCATION,
                        data.completion(),
                        "forged",
                        data.designers(),
                        "",
                        "");
        check(
                !other.save(editor, UUID.randomUUID(), id, 1, forged, record.editors()).join().ok(),
                "no credit takeover");
        var left = main.save(owner, UUID.randomUUID(), id, 1, data, "EditOne,EditTwo");
        var right = other.save(second, UUID.randomUUID(), id, 1, data, "EditOne,EditTwo");
        CompletableFuture.allOf(left, right).join();
        check(left.join().ok() != right.join().ok(), "one winner for same revision");
        check(!main.archive(editor, id, 2, false).join().ok(), "editor cannot archive");
        check(
                main.seal(admin, id, 2).join().ok() && other.view(visitor, id).join().isEmpty(),
                "admin close");
        check(
                !main.archive(owner, id, 3, true).join().ok()
                        && !main.delete(owner, id, 3).join().ok(),
                "admin seal");
        var archived = new Query("", "survival", "机器", "请先联系", "已归档");
        check(
                main.list(owner, archived, 1).join().cards().size() == 1
                        && main.list(visitor, archived, 1).join().cards().isEmpty(),
                "archive privacy");
        wire(
                LandmarkDialogs.form(
                        new LandmarkDraft(main.view(admin, id).join().orElseThrow(), admin, true),
                        token,
                        1,
                        null));
        check(main.archive(admin, id, 3, true).join().ok(), "restore");
        check(
                other.save(owner, UUID.randomUUID(), id, 4, data, "EditOne").join().ok()
                        && !main.view(second, id).join().orElseThrow().edit(second),
                "collaborator removal");
        for (int i = 0; i < 6; i++) {
            var extra =
                    new Details(
                            "机组 " + i,
                            "交通",
                            "开放",
                            new Point("other", "minecraft:overworld", i, 25, 3),
                            data.completion(),
                            "",
                            "",
                            "",
                            "");
            check(
                    other.save(second, UUID.randomUUID(), 0, 0, extra, "").join().ok(),
                    "other realm insert");
        }
        Page page = main.list(visitor, Query.ALL, 1).join();
        check(
                page.cards().size() == 6
                        && page.next()
                        && main.list(visitor, Query.ALL, 2).join().cards().size() == 1,
                "bounded paging");
        wire(LandmarkDialogs.board(page, Query.ALL, 1));
        var filter = new Query("%_", "survival", "机器", "请先联系", "我能编辑");
        check(
                other.list(editor, filter, 1).join().cards().size() == 1
                        && other.list(visitor, filter, 1).join().cards().isEmpty(),
                "filter combination");
        check(
                main.list(visitor, new Query("外部作者", "", "全部", "全部", "全部"), 1).join().cards().size()
                        == 1,
                "credit search");
        check(
                main.list(visitor, new Query("%", "", "全部", "全部", "全部"), 1).join().cards().size()
                        == 1,
                "escaped wildcard");
        db.transaction(
                        c -> {
                            check(
                                    LandmarkService.hasIdentity(c, owner.id())
                                            && LandmarkService.hasIdentity(c, editor.id()),
                                    "identity links");
                            LandmarkService.moveIdentity(c, owner.id(), moved.id());
                            check(
                                    !LandmarkService.hasIdentity(c, owner.id())
                                            && LandmarkService.hasIdentity(c, moved.id()),
                                    "identity move");
                            return null;
                        })
                .join();
        return id;
    }

    private static void checkHistoryAndDeletion(
            DatabaseService db, ServerConfig cfg, Details data) {
        var primary = new LandmarkService(db, cfg);
        var secondary = new LandmarkService(db, cfg);
        long id = primary.save(owner, UUID.randomUUID(), 0, 0, data, "EditOne").join().id();

        db.transaction(
                        c -> {
                            try (var q =
                                    c.prepareStatement(
                                            "INSERT INTO"
                                                + " facility_watch(landmark_id,revision,enabled,server_id,dimension_id,min_x,min_y,min_z,max_x,max_y,max_z,changed_ms)"
                                                + " VALUES(?,1,1,?,?,-3,78,8,-1,80,10,1)")) {
                                q.setLong(1, id);
                                q.setString(2, LOCATION.server());
                                q.setString(3, LOCATION.dimension());
                                q.executeUpdate();
                            }
                            return null;
                        })
                .join();
        var relocated =
                new Details(
                        data.name(),
                        data.type(),
                        data.access(),
                        new Point("other", "minecraft:overworld", 15, 64, 15),
                        data.completion(),
                        data.builders(),
                        data.designers(),
                        data.introduction(),
                        data.instructions());
        check(
                !secondary.save(owner, UUID.randomUUID(), id, 1, relocated, "EditOne").join().ok(),
                "active monitoring blocks cross-realm edits");
        var board =
                wire(
                        LandmarkDialogs.board(
                                primary.list(visitor, Query.ALL, 1).join(), Query.ALL, 1));
        for (String route :
                List.of("facility lookup", "facility history", "facility todo", "facility board"))
            check(board.contains(route), "directory " + route);
        var active =
                wire(
                        LandmarkDialogs.detail(
                                primary.view(owner, id).join().orElseThrow(), owner, 1));
        var actionLinks =
                List.of(
                        "facility manual ",
                        "facility notes ",
                        "facility monitor ",
                        "facility repairs ");
        for (String link : actionLinks) check(active.contains(link + id), "missing action " + link);
        check(
                !primary.delete(editor, id, 1).join().ok()
                        && !primary.delete(visitor, id, 1).join().ok(),
                "non-owner delete");
        check(primary.archive(owner, id, 1, false).join().ok(), "owner archives");
        var old = secondary.view(visitor, id).join().orElseThrow();
        check(old.archived() == 1 && !old.edit(admin) && !old.edit(owner), "read-only for all");
        check(
                secondary.list(visitor, Query.HISTORY, 1).join().cards().stream()
                                .anyMatch(x -> x.id() == id)
                        && secondary.list(visitor, Query.ALL, 1).join().cards().stream()
                                .noneMatch(x -> x.id() == id),
                "public archive, private seal");
        var history = wire(LandmarkDialogs.detail(old, visitor, 1));
        for (String link : actionLinks)
            check(history.contains(link + id), "historical record " + link);
        check(
                !history.contains("facility edit ")
                        && !history.contains("facility delete ")
                        && !history.contains("facility restore ")
                        && history.contains("维修记录"),
                "history offers records but no actions to visitors");
        var ownerHistory = wire(LandmarkDialogs.detail(old, owner, 1));
        check(
                !ownerHistory.contains("facility edit ")
                        && ownerHistory.contains("facility restore " + id),
                "owner must restore before editing");
        check(
                db.transaction(c -> FacilityWatchStore.active(c, LOCATION.server()).isEmpty())
                        .join(),
                "monitor suspended while archived");
        check(
                !primary.save(admin, UUID.randomUUID(), id, 2, data, "EditOne").join().ok(),
                "no writes on archive");
        check(!primary.delete(owner, id, 1).join().ok(), "stale delete");
        check(
                !primary.archive(editor, id, 2, true).join().ok()
                        && primary.archive(owner, id, 2, true).join().ok(),
                "restore authority");
        long event =
                db.transaction(
                                c -> {
                                    var watches = FacilityWatchStore.active(c, LOCATION.server());
                                    check(
                                            watches.size() == 1
                                                    && watches.getFirst().id() == id
                                                    && watches.getFirst().revision() == 3,
                                            "restore resumes configured region");
                                    try (var q =
                                            c.prepareStatement(
                                                    "SELECT location_text FROM facility_watch_log"
                                                        + " WHERE landmark_id=? AND category='area'"
                                                        + " ORDER BY event_id")) {
                                        q.setLong(1, id);
                                        try (var r = q.executeQuery()) {
                                            check(
                                                    r.next()
                                                            && "暂停监控".equals(r.getString(1))
                                                            && r.next()
                                                            && "恢复监控".equals(r.getString(1))
                                                            && !r.next(),
                                                    "monitor lifecycle recorded");
                                        }
                                    }
                                    long number;
                                    try (var q =
                                            c.prepareStatement(
                                                    "INSERT INTO"
                                                        + " community_event(event_key,category,occurred_at,headline,narrative,landmark_id,author_name)"
                                                        + " VALUES(?, 'manual', 1, '事件', '保留正文', ?,"
                                                        + " 'Owner')",
                                                    java.sql.Statement.RETURN_GENERATED_KEYS)) {
                                        q.setString(1, "test-" + UUID.randomUUID());
                                        q.setLong(2, id);
                                        q.executeUpdate();
                                        try (var keys = q.getGeneratedKeys()) {
                                            keys.next();
                                            number = keys.getLong(1);
                                        }
                                    }
                                    try (var q =
                                            c.prepareStatement(
                                                    "INSERT INTO"
                                                        + " community_ticket(player_uuid,event_id,signature)"
                                                        + " VALUES(?,?,'Owner')")) {
                                        q.setBytes(1, AccountService.uuidBytes(owner.id()));
                                        q.setLong(2, number);
                                        q.executeUpdate();
                                    }
                                    try (var q =
                                            c.prepareStatement(
                                                    "INSERT INTO"
                                                        + " facility_manual(landmark_id,revision,editor_uuid,updated_at)"
                                                        + " VALUES(?,1,?,1)")) {
                                        q.setLong(1, id);
                                        q.setBytes(2, AccountService.uuidBytes(owner.id()));
                                        q.executeUpdate();
                                    }
                                    return number;
                                })
                        .join();
        var d = new LandmarkDraft(primary.view(owner, id).join().orElseThrow(), owner, true);
        d.step = LandmarkDraft.Step.DELETE;
        String deletion = wire(LandmarkDialogs.form(d, UUID.randomUUID(), 1, null));
        check(
                deletion.contains("无法撤销") && deletion.contains("facility confirm"),
                "explicit irreversible confirmation");
        check(
                primary.delete(owner, id, 3).join().ok()
                        && secondary.view(admin, id).join().isEmpty()
                        && !secondary.delete(owner, id, 3).join().ok(),
                "permanent deletion");
        db.transaction(
                        c -> {
                            try (var q =
                                    c.prepareStatement(
                                            "SELECT"
                                                + " e.landmark_id,e.revision,e.narrative,t.signature"
                                                + " FROM community_event e JOIN community_ticket t"
                                                + " ON t.event_id=e.event_id WHERE e.event_id=?")) {
                                q.setLong(1, event);
                                try (var x = q.executeQuery()) {
                                    check(
                                            x.next()
                                                    && x.getLong(1) == 0
                                                    && x.getLong(2) == 1
                                                    && x.getString(3).equals("保留正文")
                                                    && x.getString(4).equals("Owner"),
                                            "chronicle detached, content retained");
                                }
                            }
                            for (String table :
                                    List.of(
                                            "landmark_editor",
                                            "facility_manual",
                                            "facility_watch",
                                            "facility_watch_log")) {
                                try (var q =
                                        c.prepareStatement(
                                                "SELECT 1 FROM "
                                                        + table
                                                        + " WHERE landmark_id=?")) {
                                    q.setLong(1, id);
                                    try (var x = q.executeQuery()) {
                                        check(!x.next(), "no dangling " + table);
                                    }
                                }
                            }
                            return null;
                        })
                .join();
    }

    private static String wire(Dialog dialog) {
        var json = Dialog.DIRECT_CODEC.encodeStart(JsonOps.INSTANCE, dialog).getOrThrow();
        Dialog.DIRECT_CODEC.parse(JsonOps.INSTANCE, json).getOrThrow();
        var buf = Unpooled.buffer();
        try {
            Dialog.CONTEXT_FREE_STREAM_CODEC.encode(buf, dialog);
            Dialog.CONTEXT_FREE_STREAM_CODEC.decode(buf);
        } finally {
            buf.release();
        }
        return json.toString();
    }

    private static void reject(Runnable action) {
        try {
            action.run();
            throw new AssertionError("invalid input accepted");
        } catch (IllegalArgumentException expected) {
        }
    }

    private static void check(boolean ok, String reason) {
        if (!ok) throw new AssertionError(reason);
    }
}
