package cn.contribution.landmark;

import static cn.contribution.landmark.FacilityManual.*;
import static cn.contribution.landmark.Landmark.*;

import cn.contribution.account.AccountService;
import cn.contribution.config.ServerConfig;
import cn.contribution.database.DatabaseService;
import cn.contribution.database.DatabaseState;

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

import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.CompletableFuture;

public final class FacilityManualChecks {
    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    private static void reject(Runnable task) {
        try {
            task.run();
            throw new AssertionError("unsafe input accepted");
        } catch (IllegalArgumentException expected) {
        }
    }

    private record State(long id, Player owner, Player editor, Player visitor, String product) {}

    public static void main(String[] args) throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        syntax();
        var cfg = new ServerConfig();
        cfg.database.mode = "embedded";
        cfg.databaseThreads = 4;
        var file = Files.createTempDirectory(Path.of("build"), "manuals-").resolve("contribution");
        State state;
        try (var db = new DatabaseService(cfg, file)) {
            check(db.start().join() == DatabaseState.AVAILABLE, "startup");
            state = exercise(db, db);
            dialogs(new FacilityManualService(db, cfg), state);
        }
        try (var db = new DatabaseService(cfg, file)) {
            check(db.start().join() == DatabaseState.AVAILABLE, "restart");
            finish(db, state);
        }
        System.out.println("FACILITY_MANUAL_PASS");
    }

    public static void shared(DatabaseService db, DatabaseService other) {
        finish(other, exercise(db, other));
        System.out.println("MYSQL_FACILITY_MANUAL_PASS");
    }

    private static Player register(AccountService accounts, String name) {
        var p = new Player(UUID.randomUUID(), false);
        accounts.registerPlayer(p.id(), name).join();
        return p;
    }

    private static void navigation(
            DatabaseService db,
            DatabaseService other,
            LandmarkService directory,
            Player owner,
            Details details) {
        var a = new FacilityManualService(db, new ServerConfig());
        var b = new FacilityManualService(other, new ServerConfig());
        var ids = new java.util.ArrayList<Long>();
        // A recent redstone producer must not obscure an older stone producer or a warehouse.
        for (String key :
                List.of(
                        "stone",
                        "redstone",
                        "glowstone",
                        "end_stone",
                        "stone_bricks",
                        "sandstone",
                        "cobblestone",
                        "other:stone")) {
            var info =
                    new Details(
                            details.name() + key,
                            "机器",
                            "开放",
                            details.point(),
                            details.completion(),
                            "",
                            "",
                            "",
                            "");
            var result = directory.save(owner, UUID.randomUUID(), 0, 0, info, "").join();
            check(result.ok(), "navigation fixture");
            long id = result.id();
            ids.add(id);
            var blank = b.manual(owner, id).join().orElseThrow();
            String item = key.contains(":") ? key : "minecraft:" + key;
            check(
                    a.save(owner, blank, Chapter.GOODS, List.of(item, "", "", "")).join().ok(),
                    "product");
        }
        long plant = ids.getFirst(), depot = ids.get(1);
        var exact = b.lookup("minecraft:stone", 1).join();
        check(
                exact.entries().size() == 1 && exact.entries().getFirst().id() == plant,
                "exact ID only");
        check(
                b.lookup("other:stone", 1).join().entries().getFirst().id() == ids.getLast(),
                "namespace");
        var page = b.lookup("石头", 1).join();
        check(
                page.more()
                        && page.entries().getFirst().id() == plant
                        && b.lookup("石头", 2).join().entries().stream()
                                .noneMatch(h -> h.id() == plant),
                "rank before page");
        check(
                a.save(
                                owner,
                                b.manual(owner, depot).join().orElseThrow(),
                                Chapter.STORAGE,
                                List.of("金锭、 minecraft:stone，铁锭", "[砂].+"),
                                true)
                        .join()
                        .ok(),
                "storage list");
        var hits = other.transaction(c -> MaterialNavigation.search(c, "stone", true, 0, 6)).join();
        check(
                hits.size() == 6
                        && hits.getFirst().id() == plant
                        && hits.get(1).id() == depot
                        && hits.get(1).match().equals("仓储"),
                "exact storage outranks partial product");
        check(
                b.lookup("minecraft:stone", 1).join().entries().size() == 2
                        && b.lookup("minecraft:iron_ingot", 1).join().entries().stream()
                                .anyMatch(h -> h.id() == depot),
                "ID maps to Chinese token");
        check(
                b.lookup("[砂].+", 1).join().entries().getFirst().id() == depot
                        && b.lookup(".*", 1).join().entries().isEmpty(),
                "literal regex punctuation");
        var positions = List.of("1 2 3", "", "", "1 2 3");
        check(
                a.save(
                                owner,
                                b.manual(owner, plant).join().orElseThrow(),
                                Chapter.PLACES,
                                positions)
                        .join()
                        .ok(),
                "places");
        check(
                b.save(
                                owner,
                                a.manual(owner, plant).join().orElseThrow(),
                                Chapter.STORAGE,
                                List.of("石头", ""),
                                true)
                        .join()
                        .ok(),
                "verify");
        var before = b.manual(owner, plant).join().orElseThrow();
        var old = before.item().data();
        var point = old.point();
        var relocated =
                new Details(
                        old.name(),
                        old.type(),
                        old.access(),
                        new Point(point.server(), point.dimension(), 13001, point.y(), point.z()),
                        old.completion(),
                        "",
                        "",
                        "",
                        "");
        check(
                directory
                        .save(
                                owner,
                                UUID.randomUUID(),
                                plant,
                                before.item().revision(),
                                relocated,
                                "")
                        .join()
                        .ok(),
                "move");
        var review = b.manual(owner, plant).join().orElseThrow();
        check(
                review.moved()
                        && review.fields().get("pickup").equals("1 2 3")
                        && review.fields().get("checked_at").equals("0"),
                "preserve old point and clear verification");
        var paused = b.lookup("minecraft:stone", 1).join().entries().getFirst();
        check(
                paused.moved() && paused.pickup().isEmpty() && paused.verified() == 0,
                "suspend stale copy");
        check(
                !a.save(owner, before, Chapter.PLACES, positions).join().ok(),
                "cannot confirm via stale form");
        check(
                !a.save(owner, review, Chapter.STORAGE, List.of("石头", ""), true).join().ok(),
                "check places first");
        check(
                a.save(owner, review, Chapter.PLACES, positions).join().ok(),
                "reconfirm existing off-site pickup");
        check(
                b.lookup("minecraft:stone", 1).join().entries().getFirst().pickup().equals("1 2 3"),
                "restore copy");
        for (long id : ids) {
            var current = b.manual(owner, id).join().orElseThrow();
            check(
                    directory.delete(owner, id, current.item().revision()).join().ok(),
                    "fixture removal");
        }
    }

    private static State exercise(DatabaseService db, DatabaseService other) {
        var cfg = new ServerConfig();
        var directory = new LandmarkService(db, cfg);
        var a = new FacilityManualService(db, cfg);
        var b = new FacilityManualService(other, cfg);
        var accounts = new AccountService(db, cfg.serverId);
        String seed = UUID.randomUUID().toString().substring(0, 8);
        var owner = register(accounts, "FmA" + seed);
        var editor = register(accounts, "FmE" + seed);
        var visitor = register(accounts, "FmV" + seed);
        var fourth = register(accounts, "FmD" + seed);
        var moved = register(accounts, "FmM" + seed);
        String product = seed + "海晶灯";
        var point = new Point(cfg.serverId, "minecraft:overworld", 15, 67, -34);
        var details =
                new Details(
                        seed + "机房",
                        "机器",
                        "开放",
                        point,
                        Instant.now().getEpochSecond(),
                        "",
                        "",
                        "",
                        "启动前检查");
        navigation(db, other, directory, owner, details);
        var created = directory.save(owner, UUID.randomUUID(), 0, 0, details, "FmE" + seed).join();
        check(created.ok(), "facility");
        long id = created.id();
        var first = b.manual(visitor, id).join().orElseThrow();
        check(first.revision() == 0 && first.fields().isEmpty(), "old entry has blank manual");
        var goods = List.of(product, seed + "%_副产", seed + "消耗品", "20 万个/h");
        check(!b.save(visitor, first, Chapter.GOODS, goods).join().ok(), "manual authorization");
        var left = a.save(owner, first, Chapter.GOODS, goods);
        var right = b.save(editor, first, Chapter.GOODS, goods);
        CompletableFuture.allOf(left, right).join();
        check(left.join().ok() != right.join().ok(), "concurrent manual revision");
        check(b.lookup(product, 1).join().entries().getFirst().id() == id, "product matches");
        check(
                b.lookup(seed + "%_", 1).join().entries().size() == 1
                        && b.lookup(seed + "消耗品", 1).join().entries().isEmpty(),
                "outputs only");
        var current = a.manual(editor, id).join().orElseThrow();
        check(
                b.save(
                                editor,
                                current,
                                Chapter.PLACES,
                                List.of("1, 70, -45", "15 67 -34", "", "-1 45 0"))
                        .join()
                        .ok(),
                "locations");
        check(
                !a.save(owner, current, Chapter.RULES, List.of("过期", "")).join().ok(),
                "stale manual rejected");
        check(
                a.save(
                                owner,
                                a.manual(owner, id).join().orElseThrow(),
                                Chapter.STEPS,
                                List.of("按下按钮", "拉下拉杆"))
                        .join()
                        .ok(),
                "steps");
        check(
                b.save(
                                editor,
                                b.manual(editor, id).join().orElseThrow(),
                                Chapter.RULES,
                                List.of("勿重复按键", "先开骨粉厂"))
                        .join()
                        .ok(),
                "rules");
        var latest = b.manual(visitor, id).join().orElseThrow();
        check(
                latest.revision() == 4
                        && "1 70 -45".equals(latest.fields().get("entrance"))
                        && latest.fields().get("products").equals(product)
                        && !latest.moved(),
                "partial updates preserve other chapters");

        check(
                a.save(
                                owner,
                                latest,
                                Chapter.STORAGE,
                                List.of("minecraft:iron_ingot", seed + "海灯"),
                                true)
                        .join()
                        .ok(),
                "warehouse chapter");
        var storage =
                b.lookup("铁锭", 1).join().entries().stream()
                        .filter(h -> h.id() == id)
                        .findFirst()
                        .orElseThrow();
        check(
                storage.match().equals("仓储")
                        && storage.verified() > 0
                        && storage.pickup().equals("-1 45 0"),
                "Chinese name maps to stored item and pickup");
        check(b.lookup(seed + "海灯", 1).join().entries().getFirst().id() == id, "alias");
        check(
                db.transaction(
                                        c ->
                                                MaterialNavigation.search(
                                                                c,
                                                                "minecraft:iron_ingot",
                                                                true,
                                                                0,
                                                                6)
                                                        .stream()
                                                        .filter(h -> h.id() == id)
                                                        .count())
                                .join()
                        == 1,
                "shared hub search");
        var post = a.add(visitor, latest.item(), "交接记录 A");
        var duplicate = b.add(visitor, latest.item(), "交接记录 B");
        CompletableFuture.allOf(post, duplicate).join();
        check(post.join().ok() != duplicate.join().ok(), "cross-node cooldown");
        var note = b.notes(owner, id, 1).join().orElseThrow().entries().getFirst();
        check(
                !a.withdraw(editor, latest.item(), note.id()).join().ok(),
                "editor cannot erase someone else's note");
        check(b.withdraw(visitor, latest.item(), note.id()).join().ok(), "author withdrawal");
        check(!b.add(visitor, latest.item(), "绕过").join().ok(), "withdrawal retains cooldown");
        check(a.add(fourth, latest.item(), "电源已关").join().ok(), "different player");
        check(
                db.transaction(
                                c -> {
                                    if (!FacilityManualService.hasIdentity(c, fourth.id()))
                                        return false;
                                    FacilityManualService.moveIdentity(c, fourth.id(), moved.id());
                                    return !FacilityManualService.hasIdentity(c, fourth.id())
                                            && FacilityManualService.hasIdentity(c, moved.id());
                                })
                        .join(),
                "identity");
        check(
                b.notes(visitor, id, 1)
                        .join()
                        .orElseThrow()
                        .entries()
                        .getFirst()
                        .author()
                        .equals(moved.id()),
                "identity reflected");

        check(directory.archive(owner, id, 1, false).join().ok(), "archive");
        var archived = b.manual(visitor, id).join().orElseThrow();
        check(
                archived.item().archived() == 1 && b.lookup(product, 1).join().entries().isEmpty(),
                "archive read-only, hidden in output search");
        check(
                !a.add(owner, archived.item(), "拒绝").join().ok()
                        && !b.save(owner, archived, Chapter.GOODS, goods).join().ok()
                        && !b.withdraw(owner, archived.item(), note.id()).join().ok(),
                "archive protects all writes");
        check(
                b.notes(visitor, id, 1).join().orElseThrow().entries().size() == 2,
                "public archive notes");
        check(directory.archive(owner, id, 2, true).join().ok(), "restore");
        check(
                !b.save(owner, latest, Chapter.GOODS, goods).join().ok(),
                "pre-archive form rejected after restore");
        return new State(id, owner, editor, visitor, product);
    }

    private static void finish(DatabaseService db, State state) {
        var cfg = new ServerConfig();
        var directory = new LandmarkService(db, cfg);
        var s = new FacilityManualService(db, cfg);
        var found = s.lookup(state.product(), 1).join();
        check(found.entries().size() == 1, "lookup after restore");
        var notes = s.notes(state.visitor(), state.id(), 1).join().orElseThrow();
        check(
                notes.entries().size() == 2 && notes.entries().getLast().message().isEmpty(),
                "persisted and withdrawn");
        check(
                s.withdraw(state.owner(), notes.item(), notes.entries().getFirst().id())
                        .join()
                        .ok(),
                "creator moderation");
        check(
                directory.delete(state.owner(), state.id(), notes.item().revision()).join().ok(),
                "delete");
        check(
                db.transaction(
                                c -> {
                                    for (String table :
                                            List.of(
                                                    "facility_manual",
                                                    "facility_note",
                                                    "facility_search_token"))
                                        try (var q =
                                                c.prepareStatement(
                                                        "SELECT 1 FROM "
                                                                + table
                                                                + " WHERE landmark_id=?")) {
                                            q.setLong(1, state.id());
                                            try (var rows = q.executeQuery()) {
                                                if (rows.next()) return false;
                                            }
                                        }
                                    return true;
                                })
                        .join(),
                "cascading delete");
    }

    private static void syntax() {
        var d = new CommandDispatcher<CommandSourceStack>();
        var root = net.minecraft.commands.Commands.literal("facility");
        FacilityManualCommands.attach(root);
        d.register(root);
        var source =
                new CommandSourceStack(
                        CommandSource.NULL,
                        Vec3.ZERO,
                        Vec2.ZERO,
                        null,
                        PermissionSet.NO_PERMISSIONS,
                        Component.literal("test"),
                        null);
        for (String args :
                List.of(
                        "lookup",
                        "lookup 海晶灯",
                        "matches 2",
                        "manual 1",
                        "manual 1 goods",
                        "notes 1",
                        "notes 1 2",
                        "write 1",
                        "withdraw 7",
                        "mform token post|留言|.")) {
            var p = d.parse("facility " + args, source);
            check(!p.getReader().canRead() && p.getContext().getCommand() != null, args);
        }
        reject(() -> validate(Chapter.PLACES, List.of("1 2 3", "1 6000 0", "", "")));
        reject(() -> validate(Chapter.STEPS, List.of("启动|停机", "")));
        reject(() -> noteText("   "));
        reject(() -> noteText("控制\n格式"));
        reject(() -> FacilityManualCommands.parse("post|正文|注入|.", "post", 1));
    }

    private static void dialogs(FacilityManualService service, State s) {
        var man = service.manual(s.owner(), s.id()).join().orElseThrow();
        check(
                wire(FacilityManualDialogs.read(man, s.editor())).contains("编辑物资")
                        && !wire(FacilityManualDialogs.read(man, s.visitor())).contains("编辑物资"),
                "editor controls");
        for (var chapter : Chapter.values()) {
            var screen =
                    (MultiActionDialog)
                            FacilityManualDialogs.edit(
                                    man,
                                    chapter,
                                    chapter.fields.stream().map(man::value).toList(),
                                    UUID.randomUUID(),
                                    true,
                                    null);
            wire(screen);
            var command = (CommandTemplate) screen.actions().getFirst().action().orElseThrow();
            var values = new HashMap<String, String>();
            for (int i = 0; i < chapter.fields.size(); i++)
                values.put("f" + i, "测".repeat(chapter.fields.get(i).length()));
            String cmd = command.template().instantiate(values);
            check(cmd.length() < 256 && !cmd.contains("$("), "vanilla command length");
            var data =
                    FacilityManualCommands.parse(
                            cmd.substring(cmd.indexOf("save|")), "save", values.size());
            check(data.getFirst().equals(values.get("f0")), "template round trip");
        }
        wire(FacilityManualDialogs.search(s.product()));
        wire(FacilityManualDialogs.results(service.lookup(s.product(), 1).join(), 1));
        var page = service.notes(s.owner(), s.id(), 1).join().orElseThrow();
        wire(FacilityManualDialogs.notes(page, s.owner(), 1));
        wire(
                FacilityManualDialogs.confirm(
                        page.item(), page.entries().getFirst(), UUID.randomUUID()));
        wire(FacilityManualDialogs.write(man.item(), UUID.randomUUID()));
    }

    private static String wire(Dialog d) {
        var json = Dialog.DIRECT_CODEC.encodeStart(JsonOps.INSTANCE, d).getOrThrow();
        Dialog.DIRECT_CODEC.parse(JsonOps.INSTANCE, json).getOrThrow();
        var buffer = Unpooled.buffer();
        try {
            Dialog.CONTEXT_FREE_STREAM_CODEC.encode(buffer, d);
            Dialog.CONTEXT_FREE_STREAM_CODEC.decode(buffer);
        } finally {
            buffer.release();
        }
        return json.toString();
    }
}
