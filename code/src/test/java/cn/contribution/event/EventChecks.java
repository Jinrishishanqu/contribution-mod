package cn.contribution.event;

import static cn.contribution.account.AccountService.uuidBytes;
import static cn.contribution.event.EventModel.*;

import cn.contribution.account.AccountService;
import cn.contribution.config.ServerConfig;
import cn.contribution.database.*;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.serialization.JsonOps;

import io.netty.buffer.Unpooled;

import net.minecraft.SharedConstants;
import net.minecraft.commands.*;
import net.minecraft.network.chat.Component;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.dialog.*;
import net.minecraft.server.dialog.action.CommandTemplate;
import net.minecraft.server.permissions.*;
import net.minecraft.world.phys.*;

import java.nio.file.*;
import java.sql.Statement;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicLong;

public final class EventChecks {
    private static final Place HOME = new Place("survival", "minecraft:overworld", -100, 70, 150);
    private static final long START = 1_893_456_000L;

    private static void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
    }

    public static void main(String[] args) throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        dialogs();
        var cfg = new ServerConfig();
        cfg.database.mode = "embedded";
        cfg.databaseThreads = 4;
        var file = Files.createTempDirectory(Path.of("build"), "events-").resolve("contribution");
        try (var db = new DatabaseService(cfg, file)) {
            check(db.start().join() == DatabaseState.AVAILABLE, "startup");
            shared(db, db);
        }
        try (var db = new DatabaseService(cfg, file)) {
            check(db.start().join() == DatabaseState.AVAILABLE, "reopen");
            check(
                    count(db, "SELECT COUNT(*) FROM community_event WHERE category='activity'")
                            == 1,
                    "reopened chronicle");
            check(count(db, "SELECT COUNT(*) FROM community_ticket") == 1, "reopened tickets");
        }
        System.out.println("EVENTS_PASS");
    }

    static Actor register(AccountService accounts, String name, boolean admin) {
        UUID id = UUID.randomUUID();
        accounts.registerPlayer(id, name).join();
        return new Actor(id, admin, HOME);
    }

    private static long count(DatabaseService db, String sql) {
        return db.transaction(
                        c -> {
                            try (var q = c.prepareStatement(sql);
                                    var r = q.executeQuery()) {
                                r.next();
                                return r.getLong(1);
                            }
                        })
                .join();
    }

    private static long facility(DatabaseService db, Actor creator) {
        return db.transaction(
                        c -> {
                            try (var q =
                                    c.prepareStatement(
                                            "INSERT INTO"
                                                + " landmark(creation_token,owner_uuid,last_editor_uuid,revision,name,facility_type,visit_status,server_id,dimension_id,block_x,block_y,block_z,completed_at,builders,designers,introduction,instructions,created_at,updated_at)"
                                                + " VALUES(?,?,?,1,'集合点','机器','开放','survival','minecraft:overworld',1,2,3,1,'','','','',1,1)",
                                            Statement.RETURN_GENERATED_KEYS)) {
                                q.setBytes(1, uuidBytes(UUID.randomUUID()));
                                q.setBytes(2, uuidBytes(creator.id()));
                                q.setBytes(3, uuidBytes(creator.id()));
                                q.executeUpdate();
                                try (var r = q.getGeneratedKeys()) {
                                    r.next();
                                    return r.getLong(1);
                                }
                            }
                        })
                .join();
    }

    public static void shared(DatabaseService db, DatabaseService other) {
        var cfg = new ServerConfig();
        cfg.mainServer = true;
        var secondary = new ServerConfig();
        secondary.mainServer = false;
        var clock = new AtomicLong(START - 1800);
        var a = new EventService(db, cfg, c -> clock.get());
        var b = new EventService(other, secondary, c -> clock.get());
        String seed = UUID.randomUUID().toString().substring(0, 8);
        var accounts = new AccountService(db, cfg.serverId);
        var admin = register(accounts, "EA" + seed, true);
        var first = register(accounts, "EB" + seed, false);
        var second = register(accounts, "EC" + seed, false);
        var plan = new Plan("开机 " + seed, "开场", START, START + 3600, 1, 0, HOME);
        check(
                !b.save(first, 0, 0, UUID.randomUUID(), plan).join().ok(),
                "non-admin publication blocked");
        var token = UUID.randomUUID();
        var created = a.save(admin, 0, 0, token, plan).join();
        long id = created.id();
        check(created.ok() && id > 0, "admin create");
        check(!b.save(admin, 0, 0, token, plan).join().ok(), "duplicate form");
        check(!b.cancel(first, id, 1).join().ok(), "unauthorized cancellation");
        check(
                b.list(first.id(), ListKind.UPCOMING, 1).join().cards().stream()
                        .anyMatch(e -> e.event().id() == id),
                "cross-server listing");
        var left = a.participate(first, id, 1, Action.JOIN);
        var right = b.participate(second, id, 1, Action.JOIN);
        CompletableFuture.allOf(left, right).join();
        check(left.join().ok() != right.join().ok(), "last place serialized");
        var guest = left.join().ok() ? first : second;
        var otherGuest = left.join().ok() ? second : first;
        check(!b.participate(guest, id, 1, Action.JOIN).join().ok(), "duplicate join");
        check(b.participate(guest, id, 1, Action.LEAVE).join().ok(), "release");
        check(a.participate(otherGuest, id, 1, Action.JOIN).join().ok(), "reuse");
        check(!a.participate(otherGuest, id, 1, Action.ARRIVE).join().ok(), "early");
        var revised = new Plan("开机仪式 " + seed, "请按时到场", START, START + 3600, 2, 0, HOME);
        check(!a.save(guest, id, 1, UUID.randomUUID(), revised).join().ok(), "player edit denied");
        check(b.save(admin, id, 1, UUID.randomUUID(), revised).join().ok(), "admin edit");
        check(!a.participate(guest, id, 1, Action.JOIN).join().ok(), "stale signup button");
        check(!a.cancel(admin, id, 1).join().ok(), "stale cancel");
        clock.set(START - 899);
        b.process().join();
        String reminders =
                "SELECT COUNT(*) FROM post_letter WHERE source_key LIKE 'event:remind:"
                        + id
                        + ":%'";
        check(count(db, reminders) == 0, "secondary cannot send");
        CompletableFuture.allOf(a.process(), a.process()).join();
        check(count(db, reminders) == 1, "single reminder");
        check(a.participate(guest, id, 2, Action.JOIN).join().ok(), "late signup");
        check(count(db, reminders) == 2, "late reminder");
        check(
                !a.save(admin, id, 2, UUID.randomUUID(), plan).join().ok(),
                "cannot shrink past registrations");
        clock.set(START);
        for (var place :
                List.of(
                        new Place("other", HOME.dimension(), -100, 70, 150),
                        new Place("survival", "minecraft:the_nether", -100, 70, 150),
                        new Place("survival", HOME.dimension(), -100, 103, 150))) {
            check(
                    !a.participate(new Actor(guest.id(), false, place), id, 2, Action.ARRIVE)
                            .join()
                            .ok(),
                    "wrong venue");
        }
        var edge =
                new Actor(
                        guest.id(), false, new Place("survival", HOME.dimension(), -100, 102, 150));
        check(b.participate(edge, id, 2, Action.ARRIVE).join().ok(), "arrival on boundary");
        check(!a.participate(guest, id, 2, Action.ARRIVE).join().ok(), "duplicate checkin");
        check(
                !a.participate(guest, id, 2, Action.LEAVE).join().ok(),
                "cannot withdraw after checkin");
        check(b.list(guest.id(), ListKind.MINE, 1).join().cards().getFirst().mine(), "mine");
        clock.set(START + 3600);
        check(!a.participate(otherGuest, id, 2, Action.ARRIVE).join().ok(), "closed");
        CompletableFuture.allOf(a.process(), a.process()).join();
        check(
                count(
                                db,
                                "SELECT COUNT(*) FROM community_ticket t JOIN community_event c ON"
                                        + " c.event_id=t.event_id WHERE c.event_key='activity:"
                                        + id
                                        + "'")
                        == 1,
                "one ticket");
        check(
                count(
                                db,
                                "SELECT COUNT(*) FROM post_letter WHERE source_key LIKE"
                                        + " 'event:ticket:"
                                        + id
                                        + ":%'")
                        == 1,
                "one receipt");
        check(b.detail(id).join().event().recorded(), "ended");
        check(
                b.list(guest.id(), ListKind.HISTORY, 1).join().cards().stream()
                        .anyMatch(e -> e.event().id() == id),
                "archive");
        long facility = facility(db, admin);
        long otherId =
                a.save(
                                admin,
                                0,
                                0,
                                UUID.randomUUID(),
                                new Plan(
                                        "集合 " + seed,
                                        "",
                                        START + 7000,
                                        START + 7600,
                                        5,
                                        facility,
                                        HOME))
                        .join()
                        .id();
        check(
                otherId > 0 && b.detail(otherId).join().event().plan().place().x() == 1,
                "facility coordinates");
        db.transaction(
                        c -> {
                            try (var q =
                                    c.prepareStatement(
                                            "DELETE FROM landmark WHERE landmark_id=?")) {
                                q.setLong(1, facility);
                                q.executeUpdate();
                            }
                            return null;
                        })
                .join();
        var detached = b.detail(otherId).join().event().plan();
        check(detached.facility() == 0 && detached.place().x() == 1, "safe detach");
        check(b.cancel(admin, otherId, 1).join().ok(), "cancel");
        check(!a.participate(guest, otherId, 1, Action.JOIN).join().ok(), "cancelled closed");
        check(
                !b.list(guest.id(), ListKind.UPCOMING, 1).join().cards().stream()
                        .anyMatch(card -> card.event().id() == otherId),
                "cancelled hidden from previews");
        check(
                a.list(guest.id(), ListKind.HISTORY, 1).join().cards().stream()
                        .anyMatch(card -> card.event().id() == otherId),
                "cancelled in history");
        check(!a.cancel(admin, otherId, 2).join().ok(), "cannot cancel twice");
        check(
                !a.save(admin, otherId, 2, UUID.randomUUID(), revised).join().ok(),
                "cancelled read-only");
        clock.set(START + 8000);
        a.process().join();
        check(
                count(
                                db,
                                "SELECT COUNT(*) FROM community_event WHERE event_key='activity:"
                                        + otherId
                                        + "'")
                        == 0,
                "no cancelled chronicle");
        check(
                count(
                                db,
                                "SELECT COUNT(*) FROM post_letter WHERE source_key='event:cancel:"
                                        + otherId
                                        + ":2'")
                        == 1,
                "cancel message");
        check(
                db.transaction(
                                c ->
                                        EventService.hasIdentity(c, admin.id())
                                                && EventService.hasIdentity(c, guest.id()))
                        .join(),
                "identity references");
        System.out.println("EVENT_SHARED_PASS");
    }

    private static String wire(Dialog d) {
        var raw = Dialog.DIRECT_CODEC.encodeStart(JsonOps.INSTANCE, d).getOrThrow();
        Dialog.DIRECT_CODEC.parse(JsonOps.INSTANCE, raw).getOrThrow();
        var buf = Unpooled.buffer();
        try {
            Dialog.CONTEXT_FREE_STREAM_CODEC.encode(buf, d);
            Dialog.CONTEXT_FREE_STREAM_CODEC.decode(buf);
        } finally {
            buf.release();
        }
        return raw.toString();
    }

    private static CommandSourceStack source(PermissionSet set) {
        return new CommandSourceStack(
                CommandSource.NULL,
                Vec3.ZERO,
                Vec2.ZERO,
                null,
                set,
                Component.literal("user"),
                null);
    }

    static void dialogs() {
        var dispatcher = new CommandDispatcher<CommandSourceStack>();
        EventCommands.register(dispatcher);
        var admin = source(LevelBasedPermissionSet.ADMIN);
        var user = source(PermissionSet.NO_PERMISSIONS);
        var token = UUID.randomUUID();
        var creator = new Actor(token, true, HOME);
        var viewer = new Actor(UUID.randomUUID(), false, HOME);
        var draft = new EventCommands.Draft(token, 1, 1, HOME, false, 100, null);
        check(
                draft.valid(token.toString(), 101)
                        && !draft.valid("wrong", 101)
                        && !draft.valid(
                                token.toString(),
                                100 + java.util.concurrent.TimeUnit.MINUTES.toNanos(10)),
                "admin token expiry");
        var form = (MultiActionDialog) EventDialogs.form(token, null, HOME, null, "");
        var template = (CommandTemplate) form.actions().getFirst().action().orElseThrow();
        String cmd =
                template.template()
                        .instantiate(
                                Map.of(
                                        "title",
                                        "开机仪式",
                                        "when",
                                        date(START),
                                        "minutes",
                                        "60",
                                        "seats",
                                        "8",
                                        "place",
                                        "#123",
                                        "note",
                                        "集合 参观"));
        check(
                parse(cmd.substring(("event admin submit " + token + " ").length()), HOME, HOME)
                                .facility()
                        == 123,
                "parse form");
        check(wire(form).contains("title"), "form codec");
        var retry = EventDialogs.retryFields("仓库参观|2027-02-29 19:30|60|10|#7|不要开机|.");
        check(
                retry != null
                        && wire(EventDialogs.form(token, null, HOME, retry, "日期无效"))
                                .contains("不要开机"),
                "invalid date preserves form");
        check(EventDialogs.retryFields("x|1|bad|3|z|f|.|.") == null, "do not echo forged form");
        var plan = new Plan("开机仪式", "欢迎参加", START, START + 3600, 8, 0, HOME);
        var e = new Event(123, 1, "Admin", plan, false, false);
        var d = new Detail(e, List.of(new Guest(viewer.id(), "Visitor", false)), START - 10);
        var p = new Page(ListKind.UPCOMING, 1, List.of(new Card(e, 1, true)), false, START - 10);
        check(
                !wire(EventDialogs.list(p, false)).contains("event admin")
                        && wire(EventDialogs.list(p, true)).contains("event admin new"),
                "publish visibility");
        check(
                !wire(EventDialogs.detail(d, viewer)).contains("event admin")
                        && wire(EventDialogs.detail(d, creator)).contains("event admin cancel"),
                "authority visibility");
        check(
                wire(EventDialogs.guests(d, 1)).contains("Visitor")
                        && wire(EventDialogs.cancel(token, d)).contains("confirm"),
                "guest and cancel");
        for (String route :
                List.of("event admin new", "event admin edit 1", "event admin cancel 1", cmd)) {
            var blocked = dispatcher.parse(route, user);
            var op = dispatcher.parse(route, source(LevelBasedPermissionSet.GAMEMASTER));
            var granted = dispatcher.parse(route, admin);
            check(
                    blocked.getReader().canRead()
                            && op.getReader().canRead()
                            && !granted.getReader().canRead()
                            && granted.getContext().getCommand() != null,
                    "admin gate " + route);
        }
        for (String route :
                List.of(
                        "event",
                        "event view 1",
                        "event upcoming 1",
                        "event mine",
                        "event history",
                        "event guests 1 2",
                        "event join 1 1",
                        "event arrive 1 1",
                        "event leave 1 1")) {
            var parsed = dispatcher.parse(route, user);
            check(
                    !parsed.getReader().canRead() && parsed.getContext().getCommand() != null,
                    "player command " + route);
        }
        for (String invalid :
                List.of(
                        "冒险|2027-02-29 10:00|60|3|#1||.",
                        "冒险|2027-02-23 10:00|0|3|这里||.",
                        "a|b|c|.")) {
            try {
                parse(invalid, HOME, HOME);
                throw new AssertionError("invalid form");
            } catch (IllegalArgumentException expected) {
            }
        }
    }
}
