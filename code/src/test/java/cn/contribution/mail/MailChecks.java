package cn.contribution.mail;

import static cn.contribution.mail.MailService.*;

import cn.contribution.account.AccountService;
import cn.contribution.config.ServerConfig;
import cn.contribution.database.*;
import cn.contribution.profile.ProfileService;
import cn.contribution.profile.ProfileService.Member;

import com.mojang.serialization.JsonOps;

import io.netty.buffer.Unpooled;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.dialog.Dialog;

import java.nio.file.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;

public final class MailChecks {
    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }

    private static Member register(DatabaseService db) {
        var id = UUID.randomUUID();
        String name = "L" + id.toString().replace("-", "").substring(0, 13);
        new AccountService(db, "survival").registerPlayer(id, name).join();
        return new Member(id, name);
    }

    public static void main(String[] args) throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var cfg = new ServerConfig();
        cfg.database.mode = "embedded";
        cfg.databaseThreads = 4;
        var file = Files.createTempDirectory(Path.of("build"), "post-").resolve("contribution");
        UUID whom;
        try (var db = new DatabaseService(cfg, file)) {
            check(db.start().join() == DatabaseState.AVAILABLE, "startup");
            shared(db, db);
            var owner = register(db);
            whom = owner.id();
            var svc = new MailService(db);
            db.transaction(
                            c -> {
                                PostOffice.send(
                                        c,
                                        owner.id(),
                                        "letter:restart",
                                        "stock",
                                        "持久化",
                                        "测试",
                                        "stock");
                                return null;
                            })
                    .join();
            var item = svc.page(whom, "inbox", 1).join().rows().getFirst();
            check(item.subject().equals("持久化"), "delivered");
            check(svc.file(whom, item.id(), true).join().ok(), "filed");
            for (String str : new String[] {"", "\n", "\u202e骗", "a|b", "§5style", "x".repeat(141)})
                check(!valid("标题", str), "filter unsafe");
            check(
                    !PostOffice.destination("op Steve")
                            && !PostOffice.destination("event admin new"),
                    "reject action");
            wire(MailDialogs.folders(true, false));
            check(
                    !wire(MailDialogs.folders(true, false)).contains("mail admin new"),
                    "no admin button");
            check(
                    wire(MailDialogs.write(UUID.randomUUID(), false, "Tester", "", "", ""))
                            .contains("$(body)"),
                    "mail template");
            var actor = register(db);
            var target = register(db);
            new ProfileService(db, cfg).post(actor.id(), target.name(), "会撤回的留言").join();
            check(
                    svc.page(target.id(), "notices", 1).join().rows().stream()
                            .anyMatch(
                                    r -> r.kind().equals("profile") && !r.body().contains("撤回的留言")),
                    "post receipt without body");
        }
        try (var db = new DatabaseService(cfg, file)) {
            check(db.start().join() == DatabaseState.AVAILABLE, "restart");
            check(
                    new MailService(db)
                            .page(whom, "archive", 1)
                            .join()
                            .rows()
                            .getFirst()
                            .subject()
                            .equals("持久化"),
                    "restart receipt");
        }
        System.out.println("MAIL_PASS");
    }

    public static void shared(DatabaseService db, DatabaseService other) {
        var a = new MailService(db);
        var b = new MailService(other);
        var alice = register(db);
        var bob = register(db);
        var eve = register(db);
        var target = b.address(bob.name().toLowerCase(Locale.ROOT)).join();
        var direct =
                new Draft(UUID.randomUUID(), alice.id(), target, "电路", "/op Steve 只是文字", false);
        check(!b.deliver(eve.id(), true, direct).join().ok(), "forged sender");
        b.accept(bob.id(), false).join();
        check(!a.deliver(alice.id(), false, direct).join().ok(), "refuse letters");
        b.accept(bob.id(), true).join();
        var x = a.deliver(alice.id(), false, direct);
        var y = b.deliver(alice.id(), false, direct);
        CompletableFuture.allOf(x, y).join();
        check(x.join().ok() != y.join().ok(), "one send");
        check(
                !b.deliver(
                                alice.id(),
                                false,
                                new Draft(UUID.randomUUID(), alice.id(), target, "标题", "补发", false))
                        .join()
                        .ok(),
                "cooldown");
        var received = b.page(bob.id(), "letters", 1).join();
        check(received.rows().size() == 1 && received.rows().getFirst().unread(), "recipient");
        long id = received.rows().getFirst().id();
        check(a.page(alice.id(), "sent", 1).join().rows().getFirst().id() == id, "outgoing");
        check(
                b.open(eve.id(), id).join() == null && !b.file(eve.id(), id, true).join().ok(),
                "only parties");
        check(a.reply(bob.id(), id).join().id().equals(alice.id()), "reply");
        check(a.reply(eve.id(), id).join() == null, "private reply");
        check(
                db.transaction(c -> MailReminders.poll(c, List.of(bob.id(), alice.id()), -1).ids())
                                .join()
                                .get(bob.id())
                        == id,
                "unread alert");
        var opened = b.open(bob.id(), id).join();
        check(!a.page(bob.id(), "letters", 1).join().rows().getFirst().unread(), "cross-node read");
        check(
                !wire(MailDialogs.detail(opened, "letters", 1)).contains("\"command\":\"/op Steve"),
                "literal message");
        check(
                wire(MailDialogs.list(received, "inbox", 1, false)).contains("/mail view"),
                "mail rows");
        check(wire(MailDialogs.review(direct, "")).contains("/mail confirm"), "confirm");
        a.file(alice.id(), id, true).join();
        check(b.page(bob.id(), "letters", 1).join().rows().size() == 1, "independent filing");
        check(a.page(alice.id(), "sent", 1).join().rows().isEmpty(), "file sent");
        var broadcast = new Draft(UUID.randomUUID(), alice.id(), null, "服务器开机", "全服通知", true);
        check(!b.deliver(alice.id(), false, broadcast).join().ok(), "admin gate");
        check(a.deliver(alice.id(), true, broadcast).join().ok(), "broadcast");
        long cutoff = b.page(bob.id(), "inbox", 1).join().newest();
        var readers = List.of(bob.id(), eve.id(), UUID.randomUUID());
        var announcement = db.transaction(c -> MailReminders.poll(c, readers, cutoff - 1)).join();
        check(
                announcement.ids().equals(Map.of(bob.id(), cutoff, eve.id(), cutoff)),
                "single announcement reaches only registered readers");
        String key = "test:" + UUID.randomUUID();
        db.transaction(
                        c -> {
                            for (int i = 0; i < 2; i++)
                                PostOffice.send(
                                        c,
                                        bob.id(),
                                        key,
                                        "event",
                                        "reminder",
                                        "only once",
                                        "event view 1");
                            return null;
                        })
                .join();
        var latest = db.transaction(c -> MailReminders.poll(c, readers, -1).ids()).join();
        check(
                latest.size() == 2
                        && latest.get(bob.id()) > cutoff
                        && latest.get(eve.id()) == cutoff,
                "private and public latest per reader");
        long top = latest.get(bob.id());
        check(
                db.transaction(c -> MailReminders.poll(c, readers, top - 1))
                        .join()
                        .ids()
                        .equals(Map.of(bob.id(), top)),
                "one new private letter does not repeat older broadcasts");
        check(
                db.transaction(c -> MailReminders.poll(c, readers, top)).join().ids().isEmpty(),
                "same high water mark");
        for (long previous : new long[] {-1, top - 2, top + 1})
            check(
                    db.transaction(c -> MailReminders.poll(c, readers, previous))
                            .join()
                            .ids()
                            .equals(latest),
                    "login, gaps, rollback and periodic reconciliation recover prior"
                            + " notifications");
        check(b.readAll(bob.id(), cutoff).join().ok(), "read previous");
        var unread = a.page(bob.id(), "unread", 1).join();
        check(
                unread.rows().size() == 1 && unread.rows().getFirst().subject().equals("reminder"),
                "preserve late mail");
        check(
                a.page(eve.id(), "unread", 1).join().rows().stream()
                        .anyMatch(q -> q.id() == cutoff),
                "per-user broadcast state");
        check(b.open(eve.id(), cutoff).join() != null, "view notices");
        check(a.file(eve.id(), cutoff, true).join().ok(), "file notice");
        check(
                b.page(bob.id(), "archive", 1).join().rows().isEmpty(),
                "independent broadcast filing");
        var after = db.transaction(c -> MailReminders.poll(c, readers, -1).ids()).join();
        check(
                after.get(bob.id()).equals(unread.newest())
                        && after.getOrDefault(eve.id(), 0L) < cutoff,
                "ignore filed announcements and keep late mail");
        check(
                db.transaction(c -> MailReminders.poll(c, List.of(), -1).ids()).join().isEmpty(),
                "empty roster");
        UUID migrated = UUID.randomUUID();
        db.transaction(
                        c -> {
                            check(hasIdentity(c, bob.id()) && !hasIdentity(c, migrated), "linked");
                            moveIdentity(c, bob.id(), migrated);
                            check(
                                    hasIdentity(c, migrated) && !hasIdentity(c, bob.id()),
                                    "migrated");
                            moveIdentity(c, migrated, bob.id());
                            return null;
                        })
                .join();
        check(b.page(bob.id(), "unread", 1).join().rows().size() == 1, "migrated view");
        System.out.println("MAIL_SHARED_PASS");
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
}
